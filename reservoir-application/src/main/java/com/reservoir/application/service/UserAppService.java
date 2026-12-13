package com.reservoir.application.service;

import com.reservoir.api.dto.PasswordResetRequest;
import com.reservoir.api.dto.UserCreateRequest;
import com.reservoir.api.dto.UserOptionResponse;
import com.reservoir.api.dto.UserResponse;
import com.reservoir.api.dto.UserUpdateRequest;
import com.reservoir.domain.ai.adapter.repository.IAiReportRepository;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.monitor.adapter.repository.IWarningRepository;
import com.reservoir.domain.user.adapter.repository.ILoginAttemptGuard;
import com.reservoir.domain.user.adapter.repository.IRoleRepository;
import com.reservoir.domain.user.adapter.repository.ITokenStore;
import com.reservoir.domain.user.adapter.repository.IUserRepository;
import com.reservoir.domain.user.model.entity.SysRoleEntity;
import com.reservoir.domain.user.model.entity.SysUserEntity;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.context.OperationLogContext;
import com.reservoir.types.exception.BusinessException;
import com.reservoir.types.annotations.OperationLog;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 用户应用服务：登录认证、用户维护与关联检查。
 * <p>密码自 P1a 起采用 bcrypt（强度 10，带盐自适应散列）替代无盐 SHA-256；
 * 登录失败统一提示"用户名或密码错误"，不区分账号不存在与密码错误。
 */
@Service
public class UserAppService {

    private static final Logger log = LoggerFactory.getLogger(UserAppService.class);

    static final String DEFAULT_PASSWORD = "123456";

    private final IUserRepository userRepository;
    private final IRoleRepository roleRepository;
    private final IInspectionRepository inspectionRepository;
    private final IHazardRepository hazardRepository;
    private final IWarningRepository warningRepository;
    private final IAiReportRepository aiReportRepository;
    private final ITokenStore tokenStore;
    private final ILoginAttemptGuard loginAttemptGuard;
    private final PasswordEncoder passwordEncoder;

    public UserAppService(IUserRepository userRepository,
                          IRoleRepository roleRepository,
                          IInspectionRepository inspectionRepository,
                          IHazardRepository hazardRepository,
                          IWarningRepository warningRepository,
                          IAiReportRepository aiReportRepository,
                          ITokenStore tokenStore,
                          ILoginAttemptGuard loginAttemptGuard,
                          PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.inspectionRepository = inspectionRepository;
        this.hazardRepository = hazardRepository;
        this.warningRepository = warningRepository;
        this.aiReportRepository = aiReportRepository;
        this.tokenStore = tokenStore;
        this.loginAttemptGuard = loginAttemptGuard;
        this.passwordEncoder = passwordEncoder;
    }

    public Map<String, Object> login(String username, String password) {
        loginAttemptGuard.checkNotLocked(username);
        SysUserEntity user = userRepository.findByUsername(username).orElse(null);
        if (user == null || user.getStatus() == null || user.getStatus() != 1
                || !verifyPassword(password, user.getPasswordHash())) {
            loginAttemptGuard.recordFailure(username);
            throw new BusinessException(401, "用户名或密码错误");
        }
        loginAttemptGuard.clear(username);
        upgradeLegacyHashIfNeeded(user, password);
        String roleCode = roleCodeOf(user.getRoleId());
        String token = tokenStore.createToken(
                new LoginUser(user.getId(), user.getUsername(), user.getRealName(), roleCode));
        Map<String, Object> userInfo = new LinkedHashMap<>();
        userInfo.put("id", user.getId());
        userInfo.put("username", user.getUsername());
        userInfo.put("realName", user.getRealName());
        userInfo.put("roleCode", roleCode);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token);
        result.put("user", userInfo);
        return result;
    }

    /** 记录账号登录审计（仅在密码校验通过后由认证入口调用，绝不记录密码与 Token） */
    @OperationLog(module = "认证", action = "登录", targetType = "SYS_USER", targetIdSpel = "#user.id()")
    public void recordLogin(LoginUser user) {
        OperationLogContext.append("账号 " + user.username() + " 登录系统");
    }

    /** 退出登录并记录审计 */
    @OperationLog(module = "认证", action = "登出", targetType = "SYS_USER", targetIdSpel = "#user.id()")
    public void logout(String token, LoginUser user) {
        tokenStore.remove(token);
        OperationLogContext.append("账号 " + user.username() + " 退出登录");
    }

    public List<UserResponse> list() {
        Map<Long, String> roleNames = roleNames();
        return userRepository.findAll().stream()
                .map(user -> toResponse(user, roleNames)).toList();
    }

    /** 启用状态员工精简选项（供管理员分派隐患与按人员筛选使用，不含手机号等敏感字段） */
    public List<UserOptionResponse> listEnabledOptions() {
        Map<Long, SysRoleEntity> roleMap = roleRepository.findAll().stream()
                .collect(Collectors.toMap(SysRoleEntity::getId, Function.identity()));
        return userRepository.findAll().stream()
                .filter(u -> u.getStatus() != null && u.getStatus() == 1)
                .map(u -> {
                    SysRoleEntity role = roleMap.get(u.getRoleId());
                    return new UserOptionResponse(
                            u.getId(),
                            u.getUsername(),
                            u.getRealName(),
                            role != null ? role.getRoleCode() : "UNKNOWN",
                            role != null ? role.getRoleName() : "未知角色");
                })
                .toList();
    }

    /** 角色下拉列表（用户管理用），只读 */
    public List<com.reservoir.api.dto.RoleResponse> listRoles() {
        return roleRepository.findAll().stream()
                .map(role -> new com.reservoir.api.dto.RoleResponse(
                        role.getId(), role.getRoleName(), role.getRoleCode(), role.getDescription()))
                .toList();
    }

    public UserResponse detail(Long id) {
        return toResponse(requireUser(id), roleNames());
    }

    @Transactional
    @OperationLog(module = "用户", action = "新增", targetType = "SYS_USER", targetIdSpel = "#result.id()")
    public UserResponse create(UserCreateRequest request) {
        if (userRepository.findByUsername(request.username()).isPresent()) {
            throw new BusinessException(409, "登录账号已存在");
        }
        requireRole(request.roleId());
        SysUserEntity user = new SysUserEntity();
        user.setUsername(request.username());
        user.setRealName(request.realName());
        user.setPhone(request.phone());
        user.setRoleId(request.roleId());
        user.setStatus(1);
        user.setPasswordHash(passwordEncoder.encode(StringUtils.hasText(request.password())
                ? request.password() : DEFAULT_PASSWORD));
        SysUserEntity saved = userRepository.save(user);
        OperationLogContext.record("账号", null, saved.getUsername());
        return detail(saved.getId());
    }

    @Transactional
    @OperationLog(module = "用户", action = "修改", targetType = "SYS_USER", targetIdParam = "id")
    public UserResponse update(Long id, UserUpdateRequest request) {
        SysUserEntity user = requireUser(id);
        requireRole(request.roleId());
        // 最后一名可用管理员：不允许停用，也不允许改成非管理员角色
        if (RoleCodes.ADMIN.equals(roleCodeOf(user.getRoleId())) && user.getStatus() == 1
                && (request.status() == 0 || !RoleCodes.ADMIN.equals(roleCodeOf(request.roleId())))) {
            ensureNotLastEnabledAdmin(id);
        }
        Long beforeRoleId = user.getRoleId();
        boolean roleChanged = !java.util.Objects.equals(beforeRoleId, request.roleId());
        boolean statusChangedToDisabled = request.status() == 0;
        user.setRealName(request.realName());
        user.setPhone(request.phone());
        user.setRoleId(request.roleId());
        user.setStatus(request.status());
        userRepository.save(user);
        // 停用或角色变更都必须撤销旧 Token：缓存的 LoginUser 携带旧 roleCode，
        // 不撤销会在 24 小时有效期内继续越权调用管理接口。
        if (statusChangedToDisabled || roleChanged) {
            tokenStore.removeByUserId(id);
            OperationLogContext.append(roleChanged ? "角色变更，强制下线" : "账号停用，强制下线");
        }
        if (request.status() == 1) {
            loginAttemptGuard.clear(user.getUsername());
        }
        OperationLogContext.append("更新账号 " + user.getUsername() + "，状态 " + request.status());
        return detail(id);
    }

    @Transactional
    @OperationLog(module = "用户", action = "重置密码", targetType = "SYS_USER", targetIdParam = "id")
    public void resetPassword(Long id, PasswordResetRequest request) {
        SysUserEntity user = requireUser(id);
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        tokenStore.removeByUserId(id);
        loginAttemptGuard.clear(user.getUsername());
        OperationLogContext.append("重置账号 " + user.getUsername() + " 的登录凭据，强制下线");
    }

    @Transactional
    @OperationLog(module = "用户", action = "删除", targetType = "SYS_USER", targetIdParam = "id")
    public void delete(Long id, Long operatorId) {
        SysUserEntity user = requireUser(id);
        if (id.equals(operatorId)) {
            throw new BusinessException(400, "不能删除当前登录账号");
        }
        if (RoleCodes.ADMIN.equals(roleCodeOf(user.getRoleId())) && user.getStatus() == 1) {
            ensureNotLastEnabledAdmin(id);
        }
        // 覆盖全部指向 sys_user(id) 的外键：巡检人、隐患四角色、预警处理人、报告生成人。
        // 隐患统计须包含作废行——外键对作废记录仍生效，漏检会触发数据库 500。
        if (inspectionRepository.countByInspectorId(id) > 0
                || hazardRepository.countRelatedToUser(id) > 0
                || warningRepository.countByHandlerId(id) > 0
                || aiReportRepository.countByGeneratedBy(id) > 0) {
            throw new BusinessException(409, "该用户存在关联的巡检、隐患、预警或报告数据，不能删除");
        }
        userRepository.deleteById(id);
        tokenStore.removeByUserId(id);
        OperationLogContext.append("删除账号 " + user.getUsername() + "（#" + id + "）");
    }

    private SysUserEntity requireUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "用户不存在: " + id));
    }

    private void requireRole(Long roleId) {
        if (roleRepository.findById(roleId).isEmpty()) {
            throw new BusinessException(404, "角色不存在: " + roleId);
        }
    }

    private void ensureNotLastEnabledAdmin(Long id) {
        Long adminRoleId = roleRepository.findByCode(RoleCodes.ADMIN)
                .map(SysRoleEntity::getId).orElse(null);
        if (adminRoleId != null
                && userRepository.countByRoleIdAndStatus(adminRoleId, 1, id) == 0) {
            throw new BusinessException(409, "系统至少需保留一名可用的管理员账号");
        }
    }

    /**
     * P1a 存量哈希平滑升级。旧版本把明文直接做无盐 SHA-256（64 位十六进制），
     * bcrypt 校验器遇到非 {@code $2a/$2b/$2y} 前缀直接返回 false，老用户会被挡在门外。
     * 因此这里先按格式分流：bcrypt 走 {@code matches}，旧摘要走 {@code sha256} 比对；
     * 旧摘要校验通过后就地重写为 bcrypt，用户无感知。
     */
    private boolean verifyPassword(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null) {
            return false;
        }
        String normalized = storedHash.trim();
        if (isBcrypt(normalized)) {
            return passwordEncoder.matches(rawPassword, normalized);
        }
        return MessageDigest.isEqual(
                sha256(rawPassword).getBytes(StandardCharsets.UTF_8),
                normalized.toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    private boolean isBcrypt(String hash) {
        return hash.startsWith("$2a$") || hash.startsWith("$2b$") || hash.startsWith("$2y$");
    }

    /** 仅在本次登录密码已校验通过后调用，迁移失败不影响登录 */
    private void upgradeLegacyHashIfNeeded(SysUserEntity user, String rawPassword) {
        String hash = user.getPasswordHash();
        if (hash == null || isBcrypt(hash.trim())) {
            return;
        }
        try {
            user.setPasswordHash(passwordEncoder.encode(rawPassword));
            userRepository.save(user);
            log.info("用户 {} 的密码哈希已由旧摘要升级为 bcrypt", user.getUsername());
        } catch (Exception ex) {
            log.warn("用户 {} 密码哈希升级失败，本次登录不受影响：{}", user.getUsername(), ex.getMessage());
        }
    }

    /** 与旧版本保持一致：明文 UTF-8 直接 SHA-256，十六进制小写，仅用于识别存量账号 */
    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String roleCodeOf(Long roleId) {
        return roleRepository.findById(roleId)
                .map(SysRoleEntity::getRoleCode).orElse("UNKNOWN");
    }

    private Map<Long, String> roleNames() {
        return roleRepository.findAll().stream()
                .collect(Collectors.toMap(SysRoleEntity::getId, SysRoleEntity::getRoleName));
    }

    private Function<SysUserEntity, UserResponse> toResponse(Map<Long, String> roleNames) {
        return user -> toResponse(user, roleNames);
    }

    private UserResponse toResponse(SysUserEntity user, Map<Long, String> roleNames) {
        return new UserResponse(user.getId(), user.getUsername(), user.getRealName(),
                user.getPhone(), user.getRoleId(), roleNames.get(user.getRoleId()),
                user.getStatus(), user.getCreateTime());
    }
}
