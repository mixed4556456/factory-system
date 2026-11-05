package com.factory.system.auth;

import java.util.UUID;

/** 会话主体。只含非敏感字段；角色由服务端会话下发，前端不得自报（R01/R08）。 */
public record Actor(UUID userId, String username, String role) {
}
