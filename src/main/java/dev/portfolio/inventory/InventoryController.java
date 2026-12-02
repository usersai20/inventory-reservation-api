package dev.portfolio.inventory;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
class InventoryController {
    private final InventoryService inventory;

    InventoryController(InventoryService inventory) {
        this.inventory = inventory;
    }

    @PostMapping("/inventory")
    @ResponseStatus(HttpStatus.CREATED)
    InventoryService.Stock create(@RequestBody NewStock request) {
        return inventory.createStock(request.sku(), request.available());
    }

    @GetMapping("/inventory/{sku}")
    InventoryService.Stock stock(@PathVariable String sku) {
        return inventory.stock(sku);
    }

    @PostMapping("/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    InventoryService.Reservation reserve(@RequestBody Hold request) {
        return inventory.reserve(request.sku(), request.quantity());
    }

    @GetMapping("/reservations/{id}")
    InventoryService.Reservation get(@PathVariable UUID id) {
        return inventory.reservation(id);
    }

    @PostMapping("/reservations/{id}/confirm")
    InventoryService.Reservation confirm(@PathVariable UUID id) {
        return inventory.confirm(id);
    }

    record NewStock(String sku, int available) {}
    record Hold(String sku, int quantity) {}
}
