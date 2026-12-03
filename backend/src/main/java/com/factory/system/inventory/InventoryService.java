package com.factory.system.inventory;

import com.factory.system.common.web.ApiException;
import com.factory.system.idempotency.IdempotencyRequestEntity;
import com.factory.system.idempotency.IdempotencyRequestRepository;
import com.factory.system.master.PartEntity;
import com.factory.system.master.PartRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 库存业务（R13 配件 / R14 成品，M）。
 *
 * 口径（08_业务规则参考.md §8 / A18-A20）：
 * - 仅手工调整：delta≠0、原因必填、调整后非负（不足拒绝，不强行负数）；不自动随到货/投产/包装/发货增减；
 * - 流水留痕 before/delta/after + 操作者 + 原因；幂等结果绑定流水 ID；
 * - 幂等（A19）沿用 R25 约定：actor+operation+key 作用域，请求摘要绑定资源与意图
 *   （inventoryType + 资源标识 + delta + reason），同键同体重放、同键异体 409；
 * - 并发（A20）：已有身份行级悲观锁；成品/配件首次创建依赖 uk 约束，冲突则重读重试，
 *   两个并发请求不得创建两个同一身份库存；
 * - 成品身份 = 规范化名称|规格|可选来源 的 SHA-256 → product_key（避免 NULL 唯一歧义）。
 */
@Service
public class InventoryService {

    /** 库存调整操作名（幂等作用域第二段；两类库存共用，资源绑定在摘要里）。 */
    public static final String OPERATION_INVENTORY_ADJUST = "inventory.adjust";

    private final PartRepository parts;
    private final PartInventoryRepository partInventories;
    private final ProductInventoryRepository productInventories;
    private final InventoryLogRepository logs;
    private final IdempotencyRequestRepository idempotency;
    private final TransactionTemplate tx;

    public InventoryService(PartRepository parts, PartInventoryRepository partInventories,
                            ProductInventoryRepository productInventories, InventoryLogRepository logs,
                            IdempotencyRequestRepository idempotency, PlatformTransactionManager txManager) {
        this.parts = parts;
        this.partInventories = partInventories;
        this.productInventories = productInventories;
        this.logs = logs;
        this.idempotency = idempotency;
        this.tx = new TransactionTemplate(txManager);
    }

    // ---------- 请求/视图 ----------

    public record AdjustPartRequest(Integer delta, String reason) {
    }

    public record AdjustProductRequest(String productName, String spec, String source,
                                       Integer delta, String reason) {
    }

    public record AdjustView(String logId, String inventoryType, String resourceKey,
                             Integer delta, Integer beforeQuantity, Integer afterQuantity,
                             boolean replayed) {
    }

    public record InventoryItemView(String inventoryId, String displayName, String spec, String source,
                                    Integer quantity, String partId, String productKey) {
    }

    public record LogView(String logId, String inventoryType, String resourceKey, String displayName,
                          Integer delta, Integer beforeQuantity, Integer afterQuantity,
                          String reason, String operatedAt) {
    }

    // ---------- R13 配件调整 ----------

    public AdjustView adjustPart(UUID partId, AdjustPartRequest req, String idemKey, UUID actorId) {
        if (idemKey == null || idemKey.isBlank() || idemKey.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "缺少有效的幂等键 Idempotency-Key");
        }
        String key = idemKey.trim();
        validateAdjustment(req.delta(), req.reason());
        String hash = requestHash("PART", partId.toString(), req.delta(), req.reason());

        var existing = idempotency.findByActorIdAndOperationAndIdemKey(actorId, OPERATION_INVENTORY_ADJUST, key);
        if (existing.isPresent()) {
            return handleExisting(existing.get(), hash);
        }

        // 首次创建库存行可能撞 uk：独立事务内重试（A20 并发安全）；
        // 幂等记录与业务同事务落库（审计失败 → 业务一并回滚，重试同键不双扣，A20 步骤 3）
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return tx.execute(status -> doAdjustPart(partId, req, actorId, key, hash));
            } catch (DataIntegrityViolationException e) {
                if (attempt == 2) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVENTORY_IDENTITY_CONFLICT",
                            "库存身份创建冲突，请重试");
                }
                // 并发首次创建撞 uk：下一轮重读并施加调整
            }
        }
        throw new IllegalStateException("unreachable");
    }

    // ---------- R14 成品调整 ----------

    public AdjustView adjustProduct(AdjustProductRequest req, String idemKey, UUID actorId) {
        if (idemKey == null || idemKey.isBlank() || idemKey.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "缺少有效的幂等键 Idempotency-Key");
        }
        String key = idemKey.trim();
        if (req.productName() == null || req.productName().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "成品名称必填");
        }
        validateAdjustment(req.delta(), req.reason());
        String productKey = productKeyOf(req.productName(), req.spec(), req.source());
        String hash = requestHash("PRODUCT", productKey, req.delta(), req.reason());

        var existing = idempotency.findByActorIdAndOperationAndIdemKey(actorId, OPERATION_INVENTORY_ADJUST, key);
        if (existing.isPresent()) {
            return handleExisting(existing.get(), hash);
        }

        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return tx.execute(status -> doAdjustProduct(req, productKey, actorId, key, hash));
            } catch (DataIntegrityViolationException e) {
                if (attempt == 2) {
                    throw new ApiException(HttpStatus.CONFLICT, "INVENTORY_IDENTITY_CONFLICT",
                            "成品身份创建冲突，请重试");
                }
            }
        }
        throw new IllegalStateException("unreachable");
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    public List<InventoryItemView> listParts(String keyword) {
        List<PartEntity> matched = keyword == null || keyword.isBlank()
                ? parts.findAll()
                : parts.searchByKeyword(keyword.trim());
        return matched.stream().map(p -> {
            var inv = partInventories.findByPartId(p.getId()).orElse(null);
            return new InventoryItemView(inv == null ? null : inv.getId().toString(),
                    p.getName(), p.getSpec(), null,
                    inv == null ? null : inv.getQuantity(), p.getId().toString(), null);
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<InventoryItemView> listProducts(String keyword) {
        List<ProductInventoryEntity> matched = keyword == null || keyword.isBlank()
                ? productInventories.findAll()
                : productInventories.searchByKeyword(keyword.trim());
        return matched.stream().map(i -> new InventoryItemView(i.getId().toString(),
                i.getProductName(), i.getSpec(), i.getSource(), i.getQuantity(), null, i.getProductKey())).toList();
    }

    @Transactional(readOnly = true)
    public List<LogView> recentLogs(String keyword, int limit) {
        var page = logs.findAll(org.springframework.data.domain.PageRequest.of(0, Math.min(Math.max(limit, 1), 200),
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "operatedAt")));
        return page.getContent().stream().map(l -> {
            String displayName;
            String resourceKey;
            if (InventoryLogEntity.TYPE_PART.equals(l.getInventoryType())) {
                PartEntity p = l.getPartId() == null ? null : parts.findById(l.getPartId()).orElse(null);
                displayName = p == null ? "-" : p.getName();
                resourceKey = l.getPartId() == null ? "-" : l.getPartId().toString();
            } else {
                var inv = l.getProductKey() == null ? null
                        : productInventories.findByProductKey(l.getProductKey()).orElse(null);
                displayName = inv == null ? "-" : inv.getProductName();
                resourceKey = l.getProductKey();
            }
            return new LogView(l.getId().toString(), l.getInventoryType(), resourceKey, displayName,
                    l.getDelta(), l.getBeforeQuantity(), l.getAfterQuantity(), l.getReason(),
                    l.getOperatedAt().toString());
        }).toList();
    }

    // ---------- 内部 ----------

    /** 独立事务内的配件调整：锁行 → 守卫 → 落库 + 流水 + 幂等记录（同事务）。 */
    private AdjustView doAdjustPart(UUID partId, AdjustPartRequest req, UUID actorId, String key, String hash) {
        PartEntity part = partId == null ? null : parts.findById(partId).orElse(null);
        if (part == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "产品不存在");
        }
        PartInventoryEntity inv = partInventories.findByPartId(partId).orElse(null);
        int before;
        if (inv == null) {
            // 首次创建：库存从 0 开始施加本次 delta（并发撞 uk 由外层重试兜底）
            before = 0;
            inv = new PartInventoryEntity();
            inv.setId(UUID.randomUUID());
            inv.setPartId(partId);
        } else {
            inv = partInventories.findWithLockById(inv.getId()).orElseThrow();
            before = inv.getQuantity();
        }
        int after = before + req.delta();
        if (after < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUANTITY_INSUFFICIENT",
                    "库存不足：当前 " + before + "，本次 " + req.delta() + "，不允许调整为负数");
        }
        InventoryLogEntity log = newLog(InventoryLogEntity.TYPE_PART, inv.getId(), partId, null,
                req.delta(), before, after, req.reason(), actorId);
        inv.setQuantity(after);
        inv.setUpdatedAt(OffsetDateTime.now());
        partInventories.save(inv);
        logs.save(log);
        saveIdempotencyRecord(actorId, key, hash, log.getId());
        return new AdjustView(log.getId().toString(), InventoryLogEntity.TYPE_PART, partId.toString(),
                req.delta(), before, after, false);
    }

    /** 独立事务内的成品调整：锁身份行 → 首建或更新 → 落库 + 流水 + 幂等记录（同事务）。 */
    private AdjustView doAdjustProduct(AdjustProductRequest req, String productKey, UUID actorId, String key, String hash) {
        ProductInventoryEntity inv = productInventories.findWithLockByProductKey(productKey).orElse(null);
        int before;
        boolean created = false;
        if (inv == null) {
            before = 0;
            inv = new ProductInventoryEntity();
            inv.setId(UUID.randomUUID());
            inv.setProductKey(productKey);
            inv.setProductName(req.productName().trim());
            inv.setSpec(blankToNull(req.spec()));
            inv.setSource(blankToNull(req.source()));
            created = true;
        } else {
            before = inv.getQuantity();
        }
        int after = before + req.delta();
        if (after < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUANTITY_INSUFFICIENT",
                    "库存不足：当前 " + before + "，本次 " + req.delta() + "，不允许调整为负数");
        }
        InventoryLogEntity log = newLog(InventoryLogEntity.TYPE_PRODUCT, inv.getId(), null, productKey,
                req.delta(), before, after, req.reason(), actorId);
        inv.setQuantity(after);
        inv.setUpdatedAt(OffsetDateTime.now());
        productInventories.save(inv);
        logs.save(log);
        saveIdempotencyRecord(actorId, key, hash, log.getId());
        if (!created) {
            // 已存在的身份，若请求改变了名称/规格/来源的显示值，按新值回写（身份键不变）
            inv.setProductName(req.productName().trim());
            inv.setSpec(blankToNull(req.spec()));
            inv.setSource(blankToNull(req.source()));
        }
        return new AdjustView(log.getId().toString(), InventoryLogEntity.TYPE_PRODUCT, productKey,
                req.delta(), before, after, false);
    }

    private InventoryLogEntity newLog(String type, UUID inventoryId, UUID partId, String productKey,
                                      int delta, int before, int after, String reason, UUID actorId) {
        var log = new InventoryLogEntity();
        log.setId(UUID.randomUUID());
        log.setInventoryType(type);
        log.setInventoryId(inventoryId);
        log.setPartId(partId);
        log.setProductKey(productKey);
        log.setDelta(delta);
        log.setBeforeQuantity(before);
        log.setAfterQuantity(after);
        log.setReason(reason);
        log.setOperatorId(actorId);
        log.setOperatedAt(OffsetDateTime.now());
        return log;
    }

    private void saveIdempotencyRecord(UUID actorId, String key, String hash, UUID logId) {
        var request = new IdempotencyRequestEntity();
        request.setId(UUID.randomUUID());
        request.setActorId(actorId);
        request.setOperation(OPERATION_INVENTORY_ADJUST);
        request.setIdemKey(key);
        request.setRequestHash(hash);
        request.setResultId(logId);
        request.setStatus("COMPLETED");
        request.setCreatedAt(OffsetDateTime.now());
        idempotency.save(request);
    }

    /** 同键命中：同体重放原流水结果；异体 409（A19：绑定资源与意图，不只绑定库存类别）。 */
    private AdjustView handleExisting(IdempotencyRequestEntity existing, String hash) {
        if (!existing.getRequestHash().equals(hash)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                    "幂等键已被不同资源或意图占用：同键必须同体（同一库存资源 + 同一 delta/原因），请更换幂等键");
        }
        if (!"COMPLETED".equals(existing.getStatus()) || existing.getResultId() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS",
                    "该幂等键的请求正在处理中，请稍后查询，勿重复发起新意图");
        }
        InventoryLogEntity log = logs.findById(existing.getResultId()).orElse(null);
        if (log == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "幂等结果缺失");
        }
        String resourceKey = InventoryLogEntity.TYPE_PART.equals(log.getInventoryType())
                ? (log.getPartId() == null ? "-" : log.getPartId().toString())
                : (log.getProductKey() == null ? "-" : log.getProductKey());
        return new AdjustView(log.getId().toString(), log.getInventoryType(), resourceKey,
                log.getDelta(), log.getBeforeQuantity(), log.getAfterQuantity(), true);
    }

    /** delta≠0、原因必填、数量守卫（A18 步骤 2）。 */
    private void validateAdjustment(Integer delta, String reason) {
        if (delta == null || delta == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "调整数量 delta 不能为 0");
        }
        if (reason == null || reason.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "调整原因必填");
        }
    }

    /** 成品身份：规范化名称|规格|来源 → SHA-256 十六进制（64 字符，避免 NULL 唯一歧义）。 */
    static String productKeyOf(String name, String spec, String source) {
        String canonical = normalize(name) + "|" + normalize(spec) + "|" + normalize(source);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    /** 幂等摘要：类型 + 资源 + 意图（A19：不只绑定库存类别）。 */
    private static String requestHash(String type, String resource, Integer delta, String reason) {
        String canonical = type + "|" + resource + "|" + delta + "|" + (reason == null ? "" : reason.trim());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
