package com.returna.oraclepossim.service.identity;

import com.returna.oraclepossim.dto.identity.CustomerActivityResponse;
import com.returna.oraclepossim.dto.identity.CustomerSummaryResponse;
import com.returna.oraclepossim.dto.identity.CustomerTransactionLineResponse;
import com.returna.oraclepossim.dto.identity.CustomerTransactionResponse;
import com.returna.oraclepossim.dto.identity.PageResponse;
import com.returna.oraclepossim.dto.identity.PurchaseLineResponse;
import com.returna.oraclepossim.dto.identity.PurchaseReturnResponse;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.identity.CustomerNotFoundException;
import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.exposure.ExposureReservation;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.posevent.PosEvent;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.posevent.PosEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionLineRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.ReturnableQuantity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class CustomerService {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 50;
    static final int MAX_QUERY_LENGTH = 255;
    static final int MAX_ACTIVITY_WINDOW = 200;
    static final String SERVER = "SERVER";
    static final String CLIENT = "CLIENT";

    private static final long NO_CUSTOMER_ID = -1L;

    private final CustomerRepository customers;
    private final RetailTransactionRepository transactions;
    private final RetailTransactionLineRepository lines;
    private final ExposureReservationRepository reservations;
    private final ActivityEventRepository activityEvents;
    private final PosEventRepository posEvents;
    private final ReturnableQuantity quantities;

    public CustomerService(CustomerRepository customers, RetailTransactionRepository transactions,
                           RetailTransactionLineRepository lines, ExposureReservationRepository reservations,
                           ActivityEventRepository activityEvents, PosEventRepository posEvents,
                           ReturnableQuantity quantities) {
        this.customers = customers;
        this.transactions = transactions;
        this.lines = lines;
        this.reservations = reservations;
        this.activityEvents = activityEvents;
        this.posEvents = posEvents;
        this.quantities = quantities;
    }

    public PageResponse<CustomerSummaryResponse> search(String query, Integer page, Integer size) {
        if (query == null || query.isBlank()) {
            throw new RequestValidationException("query is required");
        }
        String trimmed = query.trim();
        if (trimmed.length() > MAX_QUERY_LENGTH) {
            throw new RequestValidationException("query is too long");
        }
        int pageIndex = pageIndex(page);
        int pageSize = pageSize(size);
        Long customerId = exactId(trimmed);
        Page<Customer> matches = customers.search(
                likePattern(trimmed),
                customerId == null ? NO_CUSTOMER_ID : customerId,
                PageRequest.of(pageIndex, pageSize, Sort.by("id")));
        return page(matches.map(this::summary));
    }

    public CustomerSummaryResponse get(String customerId) {
        return summary(requireCustomer(customerId));
    }

    public PageResponse<PurchaseLineResponse> purchases(String customerId, String sku, Integer page, Integer size) {
        Customer customer = requireCustomer(customerId);
        int pageIndex = pageIndex(page);
        int pageSize = pageSize(size);
        String skuFilter = sku == null || sku.isBlank() ? "" : sku.trim();
        Page<RetailTransactionLine> saleLines = lines.findCompletedSaleLines(
                customer.getId(),
                skuFilter,
                PageRequest.of(pageIndex, pageSize, Sort.by(
                        Sort.Order.desc("transaction.businessDate"),
                        Sort.Order.desc("transaction.id"),
                        Sort.Order.asc("id"))));
        return page(saleLines.map(this::purchaseLine));
    }

    public PageResponse<CustomerTransactionResponse> transactions(String customerId, Integer page, Integer size) {
        Customer customer = requireCustomer(customerId);
        int pageIndex = pageIndex(page);
        int pageSize = pageSize(size);
        Page<RetailTransaction> found = transactions.findByCustomerId(
                customer.getId(),
                PageRequest.of(pageIndex, pageSize, Sort.by(
                        Sort.Order.desc("occurredAt"),
                        Sort.Order.desc("id"))));
        return page(found.map(this::transaction));
    }

    public PageResponse<CustomerActivityResponse> activity(String customerId, Integer page, Integer size) {
        Customer customer = requireCustomer(customerId);
        int pageIndex = pageIndex(page);
        int pageSize = pageSize(size);
        long window = (long) pageIndex * pageSize + pageSize;
        if (window > MAX_ACTIVITY_WINDOW) {
            throw new RequestValidationException(
                    "Activity results are limited to the most recent " + MAX_ACTIVITY_WINDOW + " events");
        }
        int fetch = (int) window;
        List<CustomerActivityResponse> merged = new ArrayList<>();
        for (ActivityEvent event : activityEvents.findByCustomerIdOrderByOccurredAtDescIdDesc(
                customer.getId(), PageRequest.of(0, fetch))) {
            merged.add(serverActivity(event));
        }
        for (PosEvent event : posEvents.findLinkedToCustomer(customer.getId(), PageRequest.of(0, fetch))) {
            merged.add(clientActivity(event, customer.getId()));
        }
        merged.sort(Comparator.comparing(CustomerActivityResponse::occurredAt).reversed()
                .thenComparing(item -> item.authoritative() ? 0 : 1)
                .thenComparing(CustomerActivityResponse::eventId));
        long total = activityEvents.countByCustomerId(customer.getId())
                + posEvents.countLinkedToCustomer(customer.getId());
        int from = pageIndex * pageSize;
        List<CustomerActivityResponse> items = from >= merged.size()
                ? List.of()
                : List.copyOf(merged.subList(from, Math.min(merged.size(), from + pageSize)));
        return new PageResponse<>(items, pageIndex, pageSize, total);
    }

    private PurchaseLineResponse purchaseLine(RetailTransactionLine line) {
        RetailTransaction sale = line.getTransaction();
        List<RetailTransactionLine> returnLines = lines.findReturnLinesForSaleLine(line.getId());
        Map<Long, ReservationState> states = reservationStates(returnLines);
        BigDecimal pending = BigDecimal.ZERO;
        List<PurchaseReturnResponse> returns = new ArrayList<>();
        for (RetailTransactionLine returnLine : returnLines) {
            RetailTransaction returnTx = returnLine.getTransaction();
            boolean reserved = states.get(returnTx.getId()) == ReservationState.RESERVED;
            if (!reserved && open(returnTx.getStatus())) {
                pending = pending.add(returnLine.getQuantity());
            }
            returns.add(new PurchaseReturnResponse(
                    returnTx.getId(),
                    returnTx.getStatus(),
                    scale4(returnLine.getQuantity()),
                    reserved));
        }
        returns.sort(Comparator.comparing(PurchaseReturnResponse::returnId));
        return new PurchaseLineResponse(
                sale.getId(),
                sale.getReceiptNumber(),
                sale.getBusinessDate(),
                sale.getOccurredAt(),
                sale.getStoreId(),
                sale.getRegisterId(),
                sale.getStatus(),
                line.getId(),
                line.getProduct().getSku(),
                line.getProduct().getDescription(),
                scale4(line.getQuantity()),
                scale4(line.getActualUnitPrice()),
                scale4(quantities.completedQuantity(line.getId())),
                scale4(quantities.reservedQuantity(line.getId())),
                scale4(pending),
                scale4(quantities.refundable(line)),
                List.copyOf(returns));
    }

    private Map<Long, ReservationState> reservationStates(List<RetailTransactionLine> returnLines) {
        List<Long> returnIds = returnLines.stream()
                .map(line -> line.getTransaction().getId())
                .distinct()
                .toList();
        if (returnIds.isEmpty()) {
            return Map.of();
        }
        return reservations.findByReturnTransactionIdIn(returnIds).stream()
                .collect(Collectors.toMap(
                        row -> row.getReturnTransaction().getId(),
                        ExposureReservation::getState,
                        (left, right) -> left));
    }

    private static boolean open(TransactionStatus status) {
        return status != TransactionStatus.COMPLETED
                && status != TransactionStatus.DENIED
                && status != TransactionStatus.CANCELLED;
    }

    private CustomerTransactionResponse transaction(RetailTransaction transaction) {
        List<CustomerTransactionLineResponse> items = transaction.getLines().stream()
                .sorted(Comparator.comparing(RetailTransactionLine::getId))
                .map(this::transactionLine)
                .toList();
        RetailTransaction original = transaction.getOriginalTransaction();
        return new CustomerTransactionResponse(
                transaction.getId(),
                transaction.getType(),
                transaction.getStatus(),
                transaction.getReceiptNumber(),
                transaction.getStoreId(),
                transaction.getRegisterId(),
                transaction.getBusinessDate(),
                transaction.getOccurredAt(),
                transaction.getSettledAt(),
                original == null ? null : original.getId(),
                items);
    }

    private CustomerTransactionLineResponse transactionLine(RetailTransactionLine line) {
        RetailTransactionLine original = line.getOriginalSaleLine();
        return new CustomerTransactionLineResponse(
                line.getId(),
                line.getProduct().getSku(),
                line.getProduct().getDescription(),
                scale4(line.getQuantity()),
                scale4(line.getActualUnitPrice()),
                original == null ? null : original.getId());
    }

    private static CustomerActivityResponse serverActivity(ActivityEvent event) {
        RetailTransaction returnTx = event.getReturnTransaction();
        RetailTransaction sale = event.getOriginalSale();
        return new CustomerActivityResponse(
                SERVER,
                true,
                event.getEventId(),
                event.getType().name(),
                event.getOccurredAt(),
                event.getOutcome(),
                returnTx == null ? null : returnTx.getId(),
                sale == null ? null : sale.getId(),
                event.getAmount(),
                event.getCurrency());
    }

    private static CustomerActivityResponse clientActivity(PosEvent event, Long customerId) {
        RetailTransaction returnTx = event.getReturnTransaction();
        RetailTransaction sale = event.getSaleTransaction();
        boolean returnMatches = returnTx != null && returnTx.getCustomer() != null
                && customerId.equals(returnTx.getCustomer().getId());
        if (sale == null && returnMatches) {
            sale = returnTx.getOriginalTransaction();
        }
        boolean saleMatches = sale != null && sale.getCustomer() != null
                && customerId.equals(sale.getCustomer().getId());
        return new CustomerActivityResponse(
                CLIENT,
                false,
                event.getEventId(),
                event.getEventName(),
                event.getOccurredAt(),
                null,
                returnMatches ? returnTx.getId() : null,
                saleMatches ? sale.getId() : null,
                null,
                null);
    }

    private Customer requireCustomer(String customerId) {
        Long id = exactId(customerId == null ? "" : customerId.trim());
        if (id == null) {
            throw new CustomerNotFoundException();
        }
        return customers.findById(id).orElseThrow(() -> new CustomerNotFoundException(id));
    }

    private CustomerSummaryResponse summary(Customer customer) {
        return new CustomerSummaryResponse(customer.getId(), customer.getName(), customer.getEmail(), customer.getPhone());
    }

    private static <T> PageResponse<T> page(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
    }

    private static int pageIndex(Integer page) {
        int value = page == null ? 0 : page;
        if (value < 0) {
            throw new RequestValidationException("page must be zero or greater");
        }
        return value;
    }

    private static int pageSize(Integer size) {
        int value = size == null ? DEFAULT_PAGE_SIZE : size;
        if (value < 1 || value > MAX_PAGE_SIZE) {
            throw new RequestValidationException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        return value;
    }

    private static Long exactId(String value) {
        if (value.isEmpty() || value.length() > 18) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return null;
            }
        }
        try {
            long id = Long.parseLong(value);
            return id > 0 ? id : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String likePattern(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static BigDecimal scale4(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(4, RoundingMode.UNNECESSARY);
    }
}
