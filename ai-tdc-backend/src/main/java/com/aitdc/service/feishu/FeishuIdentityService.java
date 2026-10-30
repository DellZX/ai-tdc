package com.aitdc.service.feishu;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.model.BackendUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 飞书用户身份映射服务：open_id → 企业邮箱 → backend_user → 自造会话 token。
 *
 * <p>背景：飞书事件里只有发送者 open_id，而 ai-tdc 的认证体系是
 * Bearer token → Redis {@code center_data:token:<token>} → user_id → backend_user。
 * 本服务把两者打通：</p>
 * <ol>
 *   <li>调飞书通讯录 API 用 open_id 换企业邮箱（需 contact:user.base:readonly 权限）</li>
 *   <li>邮箱即 backend_user.username，查库得到 ai-tdc 用户（无账号/已禁用返回 null）</li>
 *   <li>自造 token 写入 {@code center_data:token:<token>}（value=user_id，TTL 7 天与
 *       center-data 登录 token 一致），后续对话与动态工具调用均以此 token 走正常认证链路，
 *       center-data 侧无感知（视为普通已登录用户）</li>
 *   <li>open_id→{userId,email,token} 映射缓存 6 天（短于 token TTL），命中时顺带给
 *       token 续期模拟 center-data 的滑动过期；缓存丢失或 token 失效自动重建</li>
 * </ol>
 *
 * <p>离职收敛：生成时校验 enabled；token 最迟 7 天自然过期，重建时重查账号状态。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@Service
public class FeishuIdentityService {

    private static final Logger log = LoggerFactory.getLogger(FeishuIdentityService.class);

    /** 与 BearerTokenAuthenticationFilter.TOKEN_KEY_PREFIX 保持一致（center-data Redis token 空间） */
    private static final String TOKEN_KEY_PREFIX = "center_data:token:";

    /** 自造 token TTL：与 center-data generateCredentials 的 7 天对齐 */
    private static final Duration TOKEN_TTL = Duration.ofDays(7);

    /** open_id → 身份缓存 key 前缀（业务前缀 ai_tdc: 与既有约定一致） */
    private static final String IDENTITY_KEY_PREFIX = "ai_tdc:feishu:identity:";

    /** 身份缓存 TTL：短于 token TTL，到期重建时重查账号 enabled 状态 */
    private static final Duration IDENTITY_TTL = Duration.ofDays(6);

    private final FeishuService feishuService;
    private final BackendUserMapper backendUserMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public FeishuIdentityService(FeishuService feishuService,
                                 BackendUserMapper backendUserMapper,
                                 StringRedisTemplate redisTemplate) {
        this.feishuService = feishuService;
        this.backendUserMapper = backendUserMapper;
        this.redisTemplate = redisTemplate;
    }

    /**
     * 飞书用户在 ai-tdc 的映射身份。
     *
     * @param userId ai-tdc 用户 id（backend_user.id）
     * @param email  企业邮箱（backend_user.username）
     * @param token  自造 token（等价该用户完整身份，仅存在于共享 Redis 与服务进程内）
     */
    public record FeishuIdentity(Integer userId, String email, String token) {}

    /**
     * 解析飞书 open_id 对应的 ai-tdc 身份；未开通账号或账号被禁用时返回 null。
     */
    public FeishuIdentity resolve(String openId) {
        String cacheKey = IDENTITY_KEY_PREFIX + openId;

        // 1. 命中缓存则续期后直接返回；token 已失效（被淘汰/被清理）时走重建
        FeishuIdentity cached = readCache(cacheKey);
        if (cached != null && Boolean.TRUE.equals(
                redisTemplate.hasKey(TOKEN_KEY_PREFIX + cached.token()))) {
            redisTemplate.expire(cacheKey, IDENTITY_TTL);
            redisTemplate.expire(TOKEN_KEY_PREFIX + cached.token(), TOKEN_TTL);
            return cached;
        }

        // 2. 通讯录 API：open_id 换企业邮箱
        String email = getEmailByOpenId(openId);
        if (email == null || email.isBlank()) {
            log.warn("FeishuIdentityService: open_id={} 通讯录无邮箱,无法映射", openId);
            return null;
        }

        // 3. 邮箱即 username，查 ai-tdc 用户（tdc 数据源=center_data 库）
        BackendUser user = backendUserMapper.selectByUsername(email);
        if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
            log.warn("FeishuIdentityService: email={} 无对应 ai-tdc 账号或已禁用,拒绝服务", email);
            return null;
        }

        // 4. 自造 token 写入 center-data token 空间
        String token = UUID.randomUUID().toString().replace("-", "");
        redisTemplate.opsForValue().set(TOKEN_KEY_PREFIX + token, String.valueOf(user.getId()), TOKEN_TTL);

        FeishuIdentity identity = new FeishuIdentity(user.getId(), email, token);
        writeCache(cacheKey, identity);
        log.info("FeishuIdentityService: open_id={} 映射为 userId={}({}), token 已写入", openId, user.getId(), email);
        return identity;
    }

    /**
     * 调飞书通讯录 API 用 open_id 换企业邮箱。
     *
     * <p>接口：GET /open-apis/contact/v3/users/{open_id}?user_id_type=open_id</p>
     */
    private String getEmailByOpenId(String openId) {
        try {
            String resp = feishuService.getUserByOpenId(openId);
            JsonNode node = objectMapper.readTree(resp);
            if (node.path("code").asInt(-1) != 0) {
                log.warn("FeishuIdentityService: 通讯录查询失败 open_id={}, resp={}", openId, resp);
                return null;
            }
            return node.path("data").path("user").path("email").asText(null);
        } catch (Exception e) {
            log.error("FeishuIdentityService: 通讯录查询异常 open_id={}, error={}", openId, e.getMessage());
            return null;
        }
    }

    private FeishuIdentity readCache(String cacheKey) {
        String json = redisTemplate.opsForValue().get(cacheKey);
        if (json == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return new FeishuIdentity(node.path("userId").asInt(), node.path("email").asText(), node.path("token").asText());
        } catch (Exception e) {
            // 缓存内容损坏按未命中处理，走重建
            return null;
        }
    }

    private void writeCache(String cacheKey, FeishuIdentity identity) {
        try {
            String json = objectMapper.writeValueAsString(Map.of(
                "userId", identity.userId(), "email", identity.email(), "token", identity.token()));
            redisTemplate.opsForValue().set(cacheKey, json, IDENTITY_TTL);
        } catch (Exception e) {
            // 缓存写失败不影响主流程：下次消息重新映射
            log.warn("FeishuIdentityService: 身份缓存写入失败, error={}", e.getMessage());
        }
    }
}
