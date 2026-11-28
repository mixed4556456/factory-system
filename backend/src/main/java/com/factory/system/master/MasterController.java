package com.factory.system.master;

import com.factory.system.auth.AdminUserEntity;
import com.factory.system.auth.AdminUserRepository;
import com.factory.system.auth.RoleGuard;
import com.factory.system.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
    private final DepartmentRepository departments;
    private final EmployeeRepository employees;
    private final AdminUserRepository adminUsers;

    public MasterController(CustomerRepository customers, PartRepository parts, SupplierRepository suppliers,
                            DepartmentRepository departments, EmployeeRepository employees,
                            AdminUserRepository adminUsers) {
        this.customers = customers;
        this.parts = parts;
        this.suppliers = suppliers;
        this.departments = departments;
        this.employees = employees;
        this.adminUsers = adminUsers;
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

    public record DepartmentRequest(@NotBlank @Size(max = 32) String code,
                                    @NotBlank @Size(max = 128) String name) {
    }

    public record DepartmentView(UUID id, String code, String name, boolean active) {
    }

    public record EmployeeRequest(@NotBlank String username,
                                  @NotBlank @Size(max = 128) String name,
                                  @NotNull UUID departmentId) {
    }

    public record EmployeeView(UUID id, UUID adminUserId, String username, String name,
                               UUID departmentId, String departmentName, boolean active) {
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

    // ---------- 部门 / 员工（R07 生产前置基础数据；R08 部门资源范围依据） ----------

    @PostMapping("/departments")
    @Transactional
    public Map<String, Object> createDepartment(@Valid @RequestBody DepartmentRequest body,
                                                HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        if (departments.findByCode(body.code().trim()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE", "部门编码已存在");
        }
        var entity = new DepartmentEntity();
        entity.setId(UUID.randomUUID());
        entity.setCode(body.code().trim());
        entity.setName(body.name().trim());
        entity.setActive(true);
        entity.setCreatedAt(OffsetDateTime.now());
        var saved = departments.save(entity);
        return Map.of("department", toDepartmentView(saved));
    }

    @GetMapping("/departments")
    public Map<String, Object> listDepartments(HttpServletRequest request) {
        RoleGuard.require(request);
        List<DepartmentView> list = departments.findAll(Sort.by(Sort.Direction.ASC, "code"))
                .stream().map(MasterController::toDepartmentView).toList();
        return Map.of("departments", list);
    }

    @PostMapping("/employees")
    @Transactional
    public Map<String, Object> createEmployee(@Valid @RequestBody EmployeeRequest body,
                                              HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        AdminUserEntity user = adminUsers.findByUsername(body.username().trim()).orElse(null);
        if (user == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "系统账号不存在");
        }
        if (!"PRODUCTION".equals(user.getRole())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "仅生产（PRODUCTION）账号可建员工档案");
        }
        if (employees.findByAdminUserId(user.getId()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE", "该账号已有员工档案");
        }
        DepartmentEntity department = departments.findById(body.departmentId()).orElse(null);
        if (department == null || !department.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "部门不存在或已停用");
        }
        var entity = new EmployeeEntity();
        entity.setId(UUID.randomUUID());
        entity.setAdminUserId(user.getId());
        entity.setName(body.name().trim());
        entity.setDepartmentId(department.getId());
        entity.setActive(true);
        entity.setCreatedAt(OffsetDateTime.now());
        var saved = employees.save(entity);
        return Map.of("employee", toEmployeeView(saved, user, department));
    }

    @GetMapping("/employees")
    public Map<String, Object> listEmployees(HttpServletRequest request) {
        RoleGuard.require(request);
        List<EmployeeView> list = employees.findAll(Sort.by(Sort.Direction.ASC, "name")).stream()
                .map(e -> {
                    var user = adminUsers.findById(e.getAdminUserId()).orElse(null);
                    var dept = departments.findById(e.getDepartmentId()).orElse(null);
                    return new EmployeeView(e.getId(), e.getAdminUserId(),
                            user == null ? "-" : user.getUsername(), e.getName(),
                            e.getDepartmentId(), dept == null ? "-" : dept.getName(), e.isActive());
                }).toList();
        return Map.of("employees", list);
    }

    private static DepartmentView toDepartmentView(DepartmentEntity e) {
        return new DepartmentView(e.getId(), e.getCode(), e.getName(), e.isActive());
    }

    private static EmployeeView toEmployeeView(EmployeeEntity e, AdminUserEntity user,
                                               DepartmentEntity department) {
        return new EmployeeView(e.getId(), e.getAdminUserId(), user.getUsername(), e.getName(),
                e.getDepartmentId(), department.getName(), e.isActive());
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
