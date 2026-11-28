package com.factory.system.master;

import com.factory.system.auth.RoleGuard;
import com.factory.system.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 基础数据（R02 最小）：客户与产品的创建与列表。写操作仅管理员；读操作登录即可。 */
@RestController
@RequestMapping("/api/v1")
@Validated
public class MasterController {

    private final CustomerRepository customers;
    private final PartRepository parts;
    private final SupplierRepository suppliers;

    public MasterController(CustomerRepository customers, PartRepository parts, SupplierRepository suppliers) {
        this.customers = customers;
        this.parts = parts;
        this.suppliers = suppliers;
    }

    public record CustomerRequest(@NotBlank @Size(max = 128) String name,
                                  @Size(max = 64) String contact,
                                  @Size(max = 32) String phone) {
    }

    public record PartRequest(@NotBlank @Size(max = 64) String partNo,
                              @NotBlank @Size(max = 128) String name,
                              @Size(max = 255) String spec) {
    }

    public record SupplierRequest(@NotBlank @Size(max = 128) String name,
                                  @Size(max = 64) String contact,
                                  @Size(max = 32) String phone) {
    }

    public record SupplierView(UUID id, String name, String contact, String phone, boolean active) {
    }

    public record CustomerView(UUID id, String name, String contact, String phone, boolean active) {
    }

    public record PartView(UUID id, String partNo, String name, String spec, boolean active) {
    }

    @PostMapping("/customers")
    @Transactional
    public Map<String, Object> createCustomer(@Valid @RequestBody CustomerRequest body, HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        if (customers.findByName(body.name().trim()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE", "客户名称已存在");
        }
        var entity = new CustomerEntity();
        entity.setId(UUID.randomUUID());
        entity.setName(body.name().trim());
        entity.setContact(emptyToNull(body.contact()));
        entity.setPhone(emptyToNull(body.phone()));
        entity.setActive(true);
        entity.setCreatedAt(OffsetDateTime.now());
        var saved = customers.save(entity);
        return Map.of("customer", toCustomerView(saved));
    }

    @GetMapping("/customers")
    public Map<String, Object> listCustomers() {
        List<CustomerView> list = customers.findAll(Sort.by(Sort.Direction.ASC, "name"))
                .stream().map(MasterController::toCustomerView).toList();
        return Map.of("customers", list);
    }

    @PostMapping("/parts")
    @Transactional
    public Map<String, Object> createPart(@Valid @RequestBody PartRequest body, HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        if (parts.findByPartNo(body.partNo().trim()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE", "产品编号已存在");
        }
        var entity = new PartEntity();
        entity.setId(UUID.randomUUID());
        entity.setPartNo(body.partNo().trim());
        entity.setName(body.name().trim());
        entity.setSpec(emptyToNull(body.spec()));
        entity.setActive(true);
        entity.setCreatedAt(OffsetDateTime.now());
        var saved = parts.save(entity);
        return Map.of("part", toPartView(saved));
    }

    @PostMapping("/suppliers")
    @Transactional
    public Map<String, Object> createSupplier(@Valid @RequestBody SupplierRequest body, HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        if (suppliers.findByName(body.name().trim()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE", "供应商名称已存在");
        }
        var entity = new SupplierEntity();
        entity.setId(UUID.randomUUID());
        entity.setName(body.name().trim());
        entity.setContact(emptyToNull(body.contact()));
        entity.setPhone(emptyToNull(body.phone()));
        entity.setActive(true);
        entity.setCreatedAt(OffsetDateTime.now());
        var saved = suppliers.save(entity);
        return Map.of("supplier", toSupplierView(saved));
    }

    @GetMapping("/suppliers")
    public Map<String, Object> listSuppliers() {
        List<SupplierView> list = suppliers.findAll(Sort.by(Sort.Direction.ASC, "name"))
                .stream().map(MasterController::toSupplierView).toList();
        return Map.of("suppliers", list);
    }

    @GetMapping("/parts")
    public Map<String, Object> listParts() {
        List<PartView> list = parts.findAll(Sort.by(Sort.Direction.ASC, "partNo"))
                .stream().map(MasterController::toPartView).toList();
        return Map.of("parts", list);
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static CustomerView toCustomerView(CustomerEntity e) {
        return new CustomerView(e.getId(), e.getName(), e.getContact(), e.getPhone(), e.isActive());
    }

    private static PartView toPartView(PartEntity e) {
        return new PartView(e.getId(), e.getPartNo(), e.getName(), e.getSpec(), e.isActive());
    }

    private static SupplierView toSupplierView(SupplierEntity e) {
        return new SupplierView(e.getId(), e.getName(), e.getContact(), e.getPhone(), e.isActive());
    }
}
