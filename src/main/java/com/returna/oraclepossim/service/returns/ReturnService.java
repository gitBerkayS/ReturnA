package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.dto.returns.AddReturnItemRequest;
import com.returna.oraclepossim.dto.returns.CreateReturnRequest;
import com.returna.oraclepossim.dto.returns.ReturnItemResponse;
import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.returns.UpdateReturnItemRequest;
import com.returna.oraclepossim.dto.returns.UpdateReturnRequest;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.identity.CustomerNotFoundException;
import com.returna.oraclepossim.exception.returns.ReturnNotEditableException;
import com.returna.oraclepossim.exception.returns.ReturnNotFoundException;
import com.returna.oraclepossim.exception.returns.SaleNotReturnableException;
import com.returna.oraclepossim.exception.transaction.TransactionNotFoundException;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.exposure.ExposureReservation;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.ItemCondition;
import com.returna.oraclepossim.model.transaction.PriceSource;
import com.returna.oraclepossim.model.transaction.PurchaseVerification;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.ReturnBasis;
import com.returna.oraclepossim.model.transaction.ReturnReason;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionLineRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.activity.ActivityEventDraft;
import com.returna.oraclepossim.service.activity.ActivityEventRecorder;
import com.returna.oraclepossim.service.activity.ActivityEvidence;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import com.returna.oraclepossim.service.restriction.RestrictionGuard;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class ReturnService {

    private final RetailTransactionRepository transactions;
    private final RetailTransactionLineRepository lines;
    private final ReturnableQuantity quantities;
    private final CurrentEmployee currentEmployee;
    private final ReturnMapper mapper;
    private final ActivityEventRecorder events;
    private final EntityManager entityManager;
    private final FinancialLockOrder locks;
    private final RestrictionPolicy restrictionPolicy;
    private final RestrictionGuard restrictions;
    private final CustomerRepository customers;
    private final ExposureReservationRepository reservations;
    private final ProductRepository products;
    private final BlindReturnPolicy blindPolicy;
    private final ExposureClock clock;

    public ReturnService(RetailTransactionRepository transactions, RetailTransactionLineRepository lines,
                         ReturnableQuantity quantities, CurrentEmployee currentEmployee,
                         ReturnMapper mapper, ActivityEventRecorder events, EntityManager entityManager,
                         FinancialLockOrder locks, RestrictionPolicy restrictionPolicy, RestrictionGuard restrictions,
                         CustomerRepository customers, ExposureReservationRepository reservations,
                         ProductRepository products, BlindReturnPolicy blindPolicy, ExposureClock clock) {
        this.transactions = transactions;
        this.lines = lines;
        this.quantities = quantities;
        this.currentEmployee = currentEmployee;
        this.mapper = mapper;
        this.events = events;
        this.entityManager = entityManager;
        this.locks = locks;
        this.restrictionPolicy = restrictionPolicy;
        this.restrictions = restrictions;
        this.customers = customers;
        this.reservations = reservations;
        this.products = products;
        this.blindPolicy = blindPolicy;
        this.clock = clock;
    }

    @Transactional
    public ReturnResponse create(CreateReturnRequest request) {
        if (request != null && basis(request.returnBasis()) == ReturnBasis.BLIND) {
            return createBlind(request);
        }
        return createReceipt(request);
    }

    private ReturnResponse createReceipt(CreateReturnRequest request) {
        if (request == null || request.originalTransactionId() == null) {
            throw new RequestValidationException("Original transaction id is required");
        }
        if (request.customerId() != null || !blank(request.storeId()) || !blank(request.registerId())) {
            throw new RequestValidationException("A receipt return is opened from the original sale");
        }
        RetailTransaction sale = transactions.findById(request.originalTransactionId())
                .orElseThrow(() -> new TransactionNotFoundException(request.originalTransactionId()));
        if (sale.getType() != TransactionType.SALE) {
            throw new SaleNotReturnableException("A return cannot be created from another return");
        }
        if (sale.getStatus() != TransactionStatus.COMPLETED) {
            throw new SaleNotReturnableException("An incomplete sale cannot be returned");
        }
        Employee employee = currentEmployee.require();
        if (restrictionPolicy.enabled()) {
            Long customerId = sale.getCustomer() == null ? null : sale.getCustomer().getId();
            locks.lockSubjects(customerId, employee.getId());
            restrictions.assertClear(sale.getCustomer(), employee);
        }
        RetailTransaction returnTx = new RetailTransaction(
                TransactionType.RETURN,
                TransactionStatus.IN_PROGRESS,
                sale.getStoreId(),
                sale.getRegisterId(),
                sale.getBusinessDate(),
                employee);
        returnTx.setOriginalTransaction(sale);
        returnTx.setCustomer(sale.getCustomer());
        returnTx.setReturnBasis(ReturnBasis.RECEIPT);
        returnTx.setPurchaseVerification(PurchaseVerification.VERIFIED);
        return open(employee, returnTx);
    }

    private ReturnResponse createBlind(CreateReturnRequest request) {
        if (request.originalTransactionId() != null) {
            throw new RequestValidationException("A blind return cannot be linked to an original sale");
        }
        if (request.customerId() == null) {
            throw new RequestValidationException("An existing customer is required for a blind return");
        }
        String storeId = requireLocation(request.storeId(), "Store id");
        String registerId = requireLocation(request.registerId(), "Register id");
        Customer customer = customers.findById(request.customerId())
                .orElseThrow(() -> new CustomerNotFoundException(request.customerId()));
        Employee employee = currentEmployee.require();
        if (restrictionPolicy.enabled()) {
            locks.lockSubjects(customer.getId(), employee.getId());
            restrictions.assertClear(customer, employee);
        }
        RetailTransaction returnTx = new RetailTransaction(
                TransactionType.RETURN,
                TransactionStatus.IN_PROGRESS,
                storeId,
                registerId,
                LocalDate.ofInstant(clock.instant(), clock.zone()),
                employee);
        returnTx.setCustomer(customer);
        returnTx.setReturningCustomer(customer);
        returnTx.setReturnBasis(ReturnBasis.BLIND);
        returnTx.setPurchaseVerification(PurchaseVerification.UNAVAILABLE);
        return open(employee, returnTx);
    }

    private ReturnResponse open(Employee employee, RetailTransaction returnTx) {
        RetailTransaction saved = transactions.save(returnTx);
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("returnBasis", saved.getReturnBasis().name());
        evidence.put("purchaseVerification", saved.getPurchaseVerification().name());
        if (saved.isBlind() && saved.getCustomer() != null) {
            evidence.put("customerId", saved.getCustomer().getId());
        }
        events.append(new ActivityEventDraft(
                ActivityEventType.RETURN_OPENED,
                employee,
                saved,
                RefundCalculator.money(BigDecimal.ZERO),
                ActivityOutcome.COMMITTED,
                null,
                "return:" + saved.getId() + ":opened",
                ActivityEvidence.json(evidence)));
        return mapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public ReturnResponse get(Long returnId) {
        return mapper.toResponse(requireReturn(returnId));
    }

    /**
     * Sets, replaces, or clears the returning customer. The sale and the purchaser copied onto
     * the return are left as they are, so exposure and behaviour stay on that purchaser.
     */
    @Transactional
    public ReturnResponse associateCustomer(Long returnId, UpdateReturnRequest request) {
        if (request == null || !request.returningCustomerPresent()) {
            throw new RequestValidationException("Provide a returning customer id, or null to clear it");
        }
        rejectClientPrice(request.actualUnitPrice(), request.refundTotal());
        Long proposedId = request.returningCustomerId();
        if (proposedId != null && customers.findById(proposedId).isEmpty()) {
            throw new CustomerNotFoundException(proposedId);
        }
        Employee actor = currentEmployee.require();
        RetailTransaction returnTx = locks.lockReturn(returnId, actor.getId(), proposedId);
        if (returnTx.isBlind() && !Objects.equals(customerId(returnTx.getCustomer()), proposedId)) {
            throw new RequestValidationException("The customer on a blind return is fixed when the return is opened");
        }
        if (!ReturnStatePolicy.canEditItems(returnTx.getStatus()) || exposureReserved(returnId)) {
            throw new ReturnNotEditableException("Return " + returnId + " can no longer be changed");
        }
        restrictions.assertClear(returnTx, actor, null, proposedId);
        Long previousId = returnTx.getReturningCustomer() == null ? null : returnTx.getReturningCustomer().getId();
        if (Objects.equals(previousId, proposedId)) {
            return mapper.toResponse(returnTx);
        }
        Customer proposed = proposedId == null ? null : entityManager.getReference(Customer.class, proposedId);
        returnTx.setReturningCustomer(proposed);
        recordAssociation(actor, returnTx, previousId, proposedId);
        return mapper.toResponse(returnTx);
    }

    @Transactional(readOnly = true)
    public List<ReturnResponse> listHeld(String status) {
        Employee employee = currentEmployee.require();
        if (employee.getRole() != EmployeeRole.MANAGER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A manager must review held returns");
        }
        if (!TransactionStatus.PENDING_MANAGER.name().equals(status)) {
            throw new RequestValidationException("Supported status filter is PENDING_MANAGER");
        }
        return transactions.findByTypeAndStatusOrderByIdAsc(TransactionType.RETURN, TransactionStatus.PENDING_MANAGER)
                .stream()
                .map(mapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ReturnItemResponse> listItems(Long returnId) {
        return requireReturn(returnId).getLines().stream().map(mapper::toItem).toList();
    }

    @Transactional
    public ReturnItemResponse addItem(Long returnId, AddReturnItemRequest request) {
        RetailTransaction returnTx = lockEditableReturn(returnId);
        rejectClientPrice(request == null ? null : request.actualUnitPrice(), request == null ? null : request.refundTotal());
        if (returnTx.isBlind()) {
            return addBlindItem(returnTx, request);
        }
        if (request != null && !blank(request.sku())) {
            throw new RequestValidationException("A receipt return item is selected from the original sale");
        }
        if (request == null || request.originalSaleLineId() == null) {
            throw new RequestValidationException("Original sale line id is required");
        }
        BigDecimal quantity = requirePositiveQuantity(request.quantity());
        String reason = parseReason(request.reasonCode());
        String condition = parseCondition(request.condition());

        RetailTransactionLine original = lines.findById(request.originalSaleLineId())
                .orElseThrow(() -> new RequestValidationException(
                        "Sale line " + request.originalSaleLineId() + " was not found"));
        requireLineOnOriginalSale(original, returnTx);
        if (alreadySelected(returnTx, original.getId())) {
            throw new ReturnNotEditableException("This purchased item is already selected on the return");
        }
        BigDecimal remaining = remainingQuantity(original, returnTx.getId(), null);
        if (quantity.compareTo(remaining) > 0) {
            throw new RequestValidationException("Return quantity exceeds the remaining returnable quantity of "
                    + remaining.stripTrailingZeros().toPlainString());
        }

        RetailTransactionLine item = new RetailTransactionLine(original.getProduct(), quantity, original.getActualUnitPrice());
        item.setTransaction(returnTx);
        item.setOriginalSaleLine(original);
        item.setPriceSource(PriceSource.ORIGINAL_PURCHASE);
        item.setReason(reason);
        item.setCondition(condition);
        RetailTransactionLine saved = lines.saveAndFlush(item);
        if (!returnTx.getLines().contains(saved)) {
            returnTx.getLines().add(saved);
        }
        refreshProgress(returnTx);
        recordLine(ActivityEventType.RETURN_LINE_ADDED, currentEmployee.require(), returnTx, saved,
                null, null, null, false);
        return mapper.toItem(saved);
    }

    @Transactional
    public ReturnItemResponse updateItem(Long returnId, Long returnItemId, UpdateReturnItemRequest request) {
        RetailTransaction returnTx = lockEditableReturn(returnId);
        rejectClientPrice(request == null ? null : request.actualUnitPrice(), request == null ? null : request.refundTotal());
        if (request == null || (request.quantity() == null && blank(request.reasonCode()) && blank(request.condition()))) {
            throw new RequestValidationException("Provide a quantity, reason, or condition to update");
        }
        RetailTransactionLine item = lines.findByIdAndTransactionId(returnItemId, returnId)
                .orElseThrow(() -> new RequestValidationException("Return item " + returnItemId + " was not found"));
        BigDecimal previousQuantity = item.getQuantity();
        String previousReason = item.getReason();
        String previousCondition = item.getCondition();
        if (request.quantity() != null) {
            BigDecimal quantity = requirePositiveQuantity(request.quantity());
            if (returnTx.isBlind()) {
                requireBlindQuantity(quantity);
                item.setQuantity(quantity);
            } else {
                RetailTransactionLine original = item.getOriginalSaleLine();
                if (original == null) {
                    throw new RequestValidationException("Return item is not linked to a purchased line");
                }
                BigDecimal remaining = remainingQuantity(original, returnTx.getId(), item.getId());
                if (quantity.compareTo(remaining) > 0) {
                    throw new RequestValidationException("Return quantity exceeds the remaining returnable quantity of "
                            + remaining.stripTrailingZeros().toPlainString());
                }
                item.setQuantity(quantity);
                item.setActualUnitPrice(original.getActualUnitPrice());
                item.setPriceSource(PriceSource.ORIGINAL_PURCHASE);
            }
        }
        if (returnTx.isBlind()) {
            assertBlindBasket(returnTx);
        }
        if (!blank(request.reasonCode())) {
            item.setReason(parseReason(request.reasonCode()));
        }
        if (!blank(request.condition())) {
            item.setCondition(parseCondition(request.condition()));
        }
        refreshProgress(returnTx);
        boolean quantityChanged = item.getQuantity().compareTo(previousQuantity) != 0;
        boolean reasonChanged = !Objects.equals(item.getReason(), previousReason);
        boolean conditionChanged = !Objects.equals(item.getCondition(), previousCondition);
        if (quantityChanged || reasonChanged || conditionChanged) {
            recordLine(ActivityEventType.RETURN_LINE_UPDATED, currentEmployee.require(), returnTx, item,
                    quantityChanged ? previousQuantity : null,
                    reasonChanged ? previousReason : null,
                    conditionChanged ? previousCondition : null,
                    false);
        }
        return mapper.toItem(item);
    }

    @Transactional
    public void deleteItem(Long returnId, Long returnItemId) {
        RetailTransaction returnTx = lockEditableReturn(returnId);
        RetailTransactionLine item = lines.findByIdAndTransactionId(returnItemId, returnId)
                .orElseThrow(() -> new RequestValidationException("Return item " + returnItemId + " was not found"));
        returnTx.getLines().remove(item);
        lines.delete(item);
        refreshProgress(returnTx);
        recordLine(ActivityEventType.RETURN_LINE_REMOVED, currentEmployee.require(), returnTx, item,
                null, null, null, returnTx.getLines().isEmpty());
    }

    @Transactional
    public void assertQuantitiesStillReturnable(RetailTransaction returnTx) {
        if (returnTx.isBlind()) {
            assertBlindSettlement(returnTx);
            return;
        }
        lockOriginalSale(returnTx);
        for (RetailTransactionLine line : returnTx.getLines()) {
            RetailTransactionLine original = line.getOriginalSaleLine();
            if (original == null) {
                throw new RequestValidationException("Return item is not linked to a purchased line");
            }
            requireLineOnOriginalSale(original, returnTx);
            BigDecimal remaining = remainingQuantity(original, returnTx.getId(), line.getId());
            if (line.getQuantity().compareTo(remaining) > 0) {
                throw new RequestValidationException("Return quantity exceeds the remaining returnable quantity of "
                        + remaining.stripTrailingZeros().toPlainString());
            }
            BigDecimal refund = RefundCalculator.lineAmount(line.getQuantity(), original.getActualUnitPrice());
            BigDecimal refundable = RefundCalculator.lineAmount(remaining, original.getActualUnitPrice());
            if (refund.compareTo(refundable) > 0 || refund.signum() < 0) {
                throw new RequestValidationException("Refund exceeds the remaining refundable amount for the purchased item");
            }
            line.setActualUnitPrice(original.getActualUnitPrice());
        }
    }

    private ReturnItemResponse addBlindItem(RetailTransaction returnTx, AddReturnItemRequest request) {
        if (request == null || request.originalSaleLineId() != null) {
            throw new RequestValidationException("A blind return item cannot reference a sale line");
        }
        String sku = requireSku(request.sku());
        BigDecimal quantity = requirePositiveQuantity(request.quantity());
        requireBlindQuantity(quantity);
        String reason = parseReason(request.reasonCode());
        String condition = parseCondition(request.condition());
        if (returnTx.getLines().size() >= blindPolicy.getMaxLines()) {
            throw new RequestValidationException(
                    "A blind return cannot contain more than " + blindPolicy.getMaxLines() + " items");
        }
        Product product = products.findBySku(sku)
                .orElseThrow(() -> new RequestValidationException("Product " + sku + " was not found"));
        if (returnTx.getLines().stream().anyMatch(line -> line.getProduct().getId().equals(product.getId()))) {
            throw new ReturnNotEditableException("This product is already selected on the return");
        }
        BigDecimal reference = catalogueReference(product);
        BigDecimal projected = RefundCalculator.money(
                RefundCalculator.total(returnTx.getLines()).add(RefundCalculator.lineAmount(quantity, reference)));
        if (projected.compareTo(blindPolicy.getMaxRefund()) > 0) {
            throw new RequestValidationException("Blind return total cannot exceed "
                    + blindPolicy.getMaxRefund().toPlainString());
        }
        RetailTransactionLine item = new RetailTransactionLine(product, quantity, reference);
        item.setTransaction(returnTx);
        item.setPriceSource(PriceSource.CATALOGUE_REFERENCE);
        item.setReason(reason);
        item.setCondition(condition);
        RetailTransactionLine saved = lines.saveAndFlush(item);
        if (!returnTx.getLines().contains(saved)) {
            returnTx.getLines().add(saved);
        }
        refreshProgress(returnTx);
        recordLine(ActivityEventType.RETURN_LINE_ADDED, currentEmployee.require(), returnTx, saved,
                null, null, null, false);
        return mapper.toItem(saved);
    }

    private void assertBlindSettlement(RetailTransaction returnTx) {
        if (returnTx.getOriginalTransaction() != null) {
            throw new SaleNotReturnableException("A blind return cannot be linked to an original sale");
        }
        if (returnTx.getPurchaseVerification() != PurchaseVerification.UNAVAILABLE) {
            throw new RequestValidationException("Purchase verification is unavailable on a blind return");
        }
        if (returnTx.getCustomer() == null) {
            throw new RequestValidationException("An existing customer is required for a blind return");
        }
        assertBlindBasket(returnTx);
        if (!returnTx.getTenderLines().isEmpty()
                && returnTx.getTenderLines().get(0).getType() != TenderType.STORE_CREDIT) {
            throw new RequestValidationException("A blind return can only be refunded as store credit");
        }
    }

    private void assertBlindBasket(RetailTransaction returnTx) {
        if (returnTx.getLines().size() > blindPolicy.getMaxLines()) {
            throw new RequestValidationException(
                    "A blind return cannot contain more than " + blindPolicy.getMaxLines() + " items");
        }
        for (RetailTransactionLine line : returnTx.getLines()) {
            if (line.getOriginalSaleLine() != null || line.getPriceSource() != PriceSource.CATALOGUE_REFERENCE) {
                throw new RequestValidationException("A blind return item cannot reference a sale line");
            }
            requireBlindQuantity(line.getQuantity());
            if (!eligibleReference(line.getActualUnitPrice())) {
                throw new RequestValidationException("Product " + line.getProduct().getSku()
                        + " has no eligible catalogue reference price");
            }
            if (RefundCalculator.lineAmount(line.getQuantity(), line.getActualUnitPrice()).signum() <= 0) {
                throw new RequestValidationException("Product " + line.getProduct().getSku()
                        + " has no eligible catalogue reference price");
            }
        }
        BigDecimal total = RefundCalculator.total(returnTx.getLines());
        if (total.compareTo(blindPolicy.getMaxRefund()) > 0) {
            throw new RequestValidationException("Blind return total cannot exceed "
                    + blindPolicy.getMaxRefund().toPlainString());
        }
    }

    private BigDecimal catalogueReference(Product product) {
        BigDecimal price = product.getCurrentPrice();
        if (!eligibleReference(price)) {
            throw new RequestValidationException("Product " + product.getSku()
                    + " has no eligible catalogue reference price");
        }
        BigDecimal snapshot = price.setScale(4, RoundingMode.UNNECESSARY);
        if (RefundCalculator.lineAmount(BigDecimal.ONE, snapshot).signum() <= 0) {
            throw new RequestValidationException("Product " + product.getSku()
                    + " has no eligible catalogue reference price");
        }
        return snapshot;
    }

    private void requireBlindQuantity(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new RequestValidationException("Return quantity must be greater than zero");
        }
        if (quantity.scale() > 4) {
            throw new RequestValidationException("Return quantity supports at most 4 decimal places");
        }
        if (quantity.compareTo(blindPolicy.getMaxLineQuantity()) > 0) {
            throw new RequestValidationException("Blind return quantity cannot exceed "
                    + blindPolicy.getMaxLineQuantity().stripTrailingZeros().toPlainString());
        }
    }

    private static boolean eligibleReference(BigDecimal price) {
        return price != null && price.signum() > 0 && price.scale() <= 4;
    }

    private static ReturnBasis basis(String value) {
        if (blank(value)) {
            return ReturnBasis.RECEIPT;
        }
        try {
            return ReturnBasis.valueOf(value.trim());
        } catch (IllegalArgumentException ex) {
            throw new RequestValidationException("Return basis must be RECEIPT or BLIND");
        }
    }

    private static String requireSku(String sku) {
        if (blank(sku)) {
            throw new RequestValidationException("Product sku is required");
        }
        String trimmed = sku.trim();
        if (trimmed.length() > 64) {
            throw new RequestValidationException("Product sku must be 64 characters or fewer");
        }
        return trimmed;
    }

    private static String requireLocation(String value, String name) {
        if (blank(value)) {
            throw new RequestValidationException(name + " is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 32) {
            throw new RequestValidationException(name + " must be 32 characters or fewer");
        }
        return trimmed;
    }

    private static Long customerId(Customer customer) {
        return customer == null ? null : customer.getId();
    }

    private RetailTransaction requireReturn(Long returnId) {
        RetailTransaction returnTx = transactions.findById(returnId)
                .orElseThrow(() -> new ReturnNotFoundException(returnId));
        if (returnTx.getType() != TransactionType.RETURN) {
            throw new ReturnNotFoundException(returnId);
        }
        return returnTx;
    }

    /**
     * Sale, then the return. That matches the tail of the settlement lock order and does not
     * take the customer or employee lock. The return is refreshed because the unlocked read
     * may already be in this persistence context.
     */
    private RetailTransaction lockEditableReturn(Long returnId) {
        Employee actor = currentEmployee.require();
        RetailTransaction returnTx;
        if (restrictionPolicy.enabled()) {
            returnTx = locks.lockReturn(returnId, actor.getId());
        } else {
            RetailTransaction preview = requireReturn(returnId);
            if (preview.getOriginalTransaction() != null) {
                lockOriginalSale(preview);
            }
            returnTx = transactions.findLockedById(returnId)
                    .orElseThrow(() -> new ReturnNotFoundException(returnId));
            entityManager.refresh(returnTx);
            if (returnTx.getType() != TransactionType.RETURN) {
                throw new ReturnNotFoundException(returnId);
            }
        }
        if (!ReturnStatePolicy.canEditItems(returnTx.getStatus())) {
            throw new ReturnNotEditableException("Return " + returnId + " can no longer be changed");
        }
        restrictions.assertClear(returnTx, actor);
        return returnTx;
    }

    private void lockOriginalSale(RetailTransaction returnTx) {
        if (returnTx.getOriginalTransaction() == null) {
            throw new SaleNotReturnableException("Return is not linked to an original sale");
        }
        Long originalId = returnTx.getOriginalTransaction().getId();
        transactions.findLockedById(originalId)
                .orElseThrow(() -> new TransactionNotFoundException(originalId));
    }

    private void refreshProgress(RetailTransaction returnTx) {
        if (returnTx.getLines().isEmpty()) {
            clearTenders(returnTx);
            returnTx.setStatus(TransactionStatus.IN_PROGRESS);
            return;
        }
        if (returnTx.getStatus() == TransactionStatus.IN_PROGRESS) {
            returnTx.setStatus(TransactionStatus.READY_FOR_TENDER);
        }
        if (!returnTx.getTenderLines().isEmpty()) {
            BigDecimal total = RefundCalculator.total(returnTx.getLines());
            if (total.signum() <= 0) {
                clearTenders(returnTx);
            } else {
                returnTx.getTenderLines().get(0).setAmount(total);
                while (returnTx.getTenderLines().size() > 1) {
                    returnTx.getTenderLines().remove(returnTx.getTenderLines().size() - 1);
                }
            }
        }
    }

    private void clearTenders(RetailTransaction returnTx) {
        returnTx.getTenderLines().clear();
    }

    private BigDecimal remainingQuantity(RetailTransactionLine original, Long currentReturnId, Long excludeLineId) {
        return quantities.remaining(original, currentReturnId, excludeLineId);
    }

    private boolean alreadySelected(RetailTransaction returnTx, Long originalSaleLineId) {
        return returnTx.getLines().stream()
                .anyMatch(line -> line.getOriginalSaleLine() != null
                        && originalSaleLineId.equals(line.getOriginalSaleLine().getId()));
    }

    private void requireLineOnOriginalSale(RetailTransactionLine original, RetailTransaction returnTx) {
        if (original.getTransaction() == null
                || original.getTransaction().getType() != TransactionType.SALE
                || !original.getTransaction().getId().equals(returnTx.getOriginalTransaction().getId())) {
            throw new RequestValidationException(
                    "Sale line " + original.getId() + " is not part of the original sale");
        }
    }

    private static BigDecimal requirePositiveQuantity(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new RequestValidationException("Return quantity must be greater than zero");
        }
        return quantity;
    }

    private static void rejectClientPrice(BigDecimal actualUnitPrice, BigDecimal refundTotal) {
        if (actualUnitPrice != null || refundTotal != null) {
            throw new RequestValidationException(
                    "Refund amounts are calculated by the server and cannot be submitted by the client");
        }
    }

    private static String parseReason(String reasonCode) {
        if (blank(reasonCode)) {
            throw new RequestValidationException("Return reason is required");
        }
        try {
            return ReturnReason.valueOf(reasonCode.trim()).name();
        } catch (IllegalArgumentException ex) {
            throw new RequestValidationException(
                    "Return reason must be one of DEFECTIVE, CHANGED_MIND, WRONG_ITEM, DAMAGED");
        }
    }

    private static String parseCondition(String condition) {
        if (blank(condition)) {
            throw new RequestValidationException("Item condition is required");
        }
        try {
            return ItemCondition.valueOf(condition.trim()).name();
        } catch (IllegalArgumentException ex) {
            throw new RequestValidationException("Item condition must be one of NEW, OPENED, DAMAGED, USED");
        }
    }

    private void recordLine(ActivityEventType type, Employee actor, RetailTransaction returnTx,
                            RetailTransactionLine item, BigDecimal previousQuantity, String previousReason,
                            String previousCondition, boolean tenderCleared) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("lineId", item.getId());
        evidence.put("returnBasis", returnTx.getReturnBasis().name());
        evidence.put("purchaseVerification", returnTx.getPurchaseVerification().name());
        RetailTransactionLine original = item.getOriginalSaleLine();
        evidence.put("saleLineId", original == null ? null : original.getId());
        evidence.put("sku", item.getProduct().getSku());
        if (item.getPriceSource() != null) {
            evidence.put("priceSource", item.getPriceSource().name());
        }
        evidence.put("unitPrice", RefundCalculator.money(RefundCalculator.unitPrice(item)).toPlainString());
        evidence.put("quantity", plain(item.getQuantity()));
        if (previousQuantity != null) {
            evidence.put("previousQuantity", plain(previousQuantity));
        }
        evidence.put("reason", item.getReason());
        if (previousReason != null) {
            evidence.put("previousReason", previousReason);
        }
        evidence.put("condition", item.getCondition());
        if (previousCondition != null) {
            evidence.put("previousCondition", previousCondition);
        }
        evidence.put("lineAmount", RefundCalculator.lineAmount(item.getQuantity(), RefundCalculator.unitPrice(item))
                .toPlainString());
        if (tenderCleared) {
            evidence.put("tenderCleared", true);
        }
        events.append(new ActivityEventDraft(
                type,
                actor,
                returnTx,
                RefundCalculator.total(returnTx.getLines()),
                ActivityOutcome.COMMITTED,
                null,
                null,
                ActivityEvidence.json(evidence)));
    }

    private boolean exposureReserved(Long returnId) {
        ExposureReservation reservation = reservations.findByReturnTransactionId(returnId).orElse(null);
        return reservation != null && reservation.getState() == ReservationState.RESERVED;
    }

    private void recordAssociation(Employee actor, RetailTransaction returnTx, Long previousId, Long proposedId) {
        RetailTransaction sale = returnTx.getOriginalTransaction();
        Long purchaserId = sale == null || sale.getCustomer() == null ? null : sale.getCustomer().getId();
        events.append(new ActivityEventDraft(
                ActivityEventType.RETURN_CUSTOMER_ASSOCIATED,
                actor,
                returnTx,
                RefundCalculator.total(returnTx.getLines()),
                ActivityOutcome.COMMITTED,
                null,
                null,
                associationEvidence(
                        returnTx.getId(),
                        sale == null ? null : sale.getId(),
                        purchaserId,
                        previousId,
                        proposedId)));
    }

    private static String associationEvidence(Long returnId, Long saleId, Long purchaserId, Long previousId,
                                              Long proposedId) {
        return "{\"returnId\":" + returnId
                + ",\"saleId\":" + jsonId(saleId)
                + ",\"originalPurchaserId\":" + jsonId(purchaserId)
                + ",\"previousReturningCustomerId\":" + jsonId(previousId)
                + ",\"returningCustomerId\":" + jsonId(proposedId)
                + "}";
    }

    private static String jsonId(Long id) {
        return id == null ? "null" : Long.toString(id);
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
