package com.returna.oraclepossim.controller.returns;

import com.returna.oraclepossim.dto.returns.AddReturnItemRequest;
import com.returna.oraclepossim.dto.returns.ReturnItemResponse;
import com.returna.oraclepossim.dto.returns.UpdateReturnItemRequest;
import com.returna.oraclepossim.service.returns.ReturnService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/returns/{returnId}/items")
public class ReturnItemController {

    private final ReturnService returnService;

    public ReturnItemController(ReturnService returnService) {
        this.returnService = returnService;
    }

    @PostMapping
    public ResponseEntity<ReturnItemResponse> add(@PathVariable Long returnId, @RequestBody AddReturnItemRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(returnService.addItem(returnId, request));
    }

    @GetMapping
    public List<ReturnItemResponse> list(@PathVariable Long returnId) {
        return returnService.listItems(returnId);
    }

    @PatchMapping("/{returnItemId}")
    public ReturnItemResponse update(@PathVariable Long returnId, @PathVariable Long returnItemId,
                                     @RequestBody UpdateReturnItemRequest request) {
        return returnService.updateItem(returnId, returnItemId, request);
    }

    @DeleteMapping("/{returnItemId}")
    public ResponseEntity<Void> delete(@PathVariable Long returnId, @PathVariable Long returnItemId) {
        returnService.deleteItem(returnId, returnItemId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{returnItemId}/price-limits")
    public ResponseEntity<Void> priceLimits(@PathVariable Long returnId, @PathVariable Long returnItemId) {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).build();
    }
}
