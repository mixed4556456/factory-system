-- V2 认证种子：写入唯一初始管理员（R01 前置）。
-- 约定（docs/operations.md）：
-- - 初始口令仅用于本地开发/演示，首次交付说明中告知；生产环境不存在默认口令。
-- - 口令为 BCrypt（cost=10）哈希，数据库不存明文。
-- - 写法使用 INSERT...SELECT...WHERE NOT EXISTS，兼容 PostgreSQL 与 H2（PG 兼容模式）。

INSERT INTO admin_user (id, username, password_hash, role, active, created_at)
SELECT '11111111-1111-1111-1111-111111111111', 'admin',
       '$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO',
       'ADMIN', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = 'admin');
