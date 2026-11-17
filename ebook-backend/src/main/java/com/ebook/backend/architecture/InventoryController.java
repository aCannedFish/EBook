package com.ebook.backend.architecture;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Saga 的库存参与方；所有 RPC 都校验服务凭证并操作原书城的真实库存表。 */
@RestController
@RequestMapping("/internal/inventory")
@Profile("!test")
public class InventoryController {
    private final InventoryService inventory;
    private final ServiceAuth auth;

    public InventoryController(InventoryService inventory, ServiceAuth auth) {
        this.inventory = inventory;
        this.auth = auth;
    }

    @PostMapping("/reserve")
    public List<Map<String, Object>> reserve(
            @RequestHeader(value = "X-EBook-Service-Key", required = false) String key,
            @RequestBody InventoryService.Request request) {
        auth.require(key);
        return inventory.reserve(request);
    }

    @PostMapping("/{id}/release")
    public void release(
            @RequestHeader(value = "X-EBook-Service-Key", required = false) String key,
            @PathVariable String id) {
        auth.require(key);
        inventory.release(id);
    }

    @PostMapping("/{id}/confirm")
    public void confirm(
            @RequestHeader(value = "X-EBook-Service-Key", required = false) String key,
            @PathVariable String id) {
        auth.require(key);
        inventory.confirm(id);
    }
}
