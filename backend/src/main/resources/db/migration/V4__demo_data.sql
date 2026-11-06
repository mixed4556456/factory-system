-- V4 受控演示数据（R26 合成演示用；重复执行安全）。
-- 初始客户与产品仅用于本地演示与集成测试；如需更换，通过受控页面/接口维护，不物理删行。

INSERT INTO customer (id, name, contact, phone, active, created_at)
SELECT '22222222-2222-2222-2222-222222222222', '演示机械厂', '王经理', '13800000000', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM customer WHERE name = '演示机械厂');

INSERT INTO part (id, part_no, name, spec, active, created_at)
SELECT '33333333-3333-3333-3333-333333333301', 'P-001', '伺服电机座', '铝合金 6061', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM part WHERE part_no = 'P-001');

INSERT INTO part (id, part_no, name, spec, active, created_at)
SELECT '33333333-3333-3333-3333-333333333302', 'P-002', '传动法兰盘', '45# 钢', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM part WHERE part_no = 'P-002');
