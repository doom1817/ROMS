package com.reservoir.application.service;

import com.reservoir.api.dto.PasswordResetRequest;
import com.reservoir.api.dto.UserCreateRequest;
import com.reservoir.api.dto.UserResponse;
import com.reservoir.api.dto.UserUpdateRequest;
import com.reservoir.domain.ai.adapter.repository.IAiReportRepository;
import com.reservoir.domain.inspection.adapter.repository.IHazardRepository;
import com.reservoir.domain.inspection.adapter.repository.IInspectionRepository;
import com.reservoir.domain.user.adapter.repository.IRoleRepository;
import com.reservoir.domain.user.adapter.repository.IUserRepository;
import com.reservoir.domain.user.model.entity.SysRoleEntity;
import com.reservoir.domain.user.model.entity.SysUserEntity;
import com.reservoir.infrastructure.token.TokenService;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.exception.BusinessException;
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
 * <p>密码当前为 SHA-256 摘要，与旧系统及演示数据保持一致；改进方案 P1a 阶段统一切换 bcrypt，
 * 届时在此替换摘要实现并重置演示账号哈希。
 */
@Service
public class UserAppService {

    static final String DEFAULT_PASSWORD = "123456";

    private final IUserRepository userRepository;
    private final IRoleRepository roleRepository;
    private final IInspectionRepository inspectionRepository;
    private final IHazardRepository hazardRepository;
    private final IAiReportRepository aiReportRepository;
    private final TokenService tokenService;

    public UserAppService(IUserRepository userRepository,
                          IRoleRepository roleRepository,
                          IInspectionRepository inspectionRepository,
                          IHazardRepository hazardRepository,
                          IAiReportRepository aiReportRepository,
                          TokenService tokenService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.inspectionRepository = inspectionRepository;
        this.hazardRepository = hazardRepository;
        this.aiReportRepository = aiReportRepository;
        this.tokenService = tokenService;
    }

    public Map<String, Object> login(String username, String password) {
        SysUserEntity user = userRepository.findByUsername(username).orElse(null);
        if (user == null || user.getStatus() == null || user.getStatus() != 1
                || !sha256(password).equalsIgnoreCase(user.getPasswordHash())) {
            throw new BusinessException(401, "用户名或密码错误");
        }
        String roleCode = roleCodeOf(user.getRoleId());
        String token = tokenService.createToken(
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

    public List<UserResponse> list() {
        Map<Long, String> roleNames = roleNames();
        return userRepository.findAll().stream()
                .map(user -> toResponse(user, roleNames)).toList();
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
        user.setPasswordHash(sha256(StringUtils.hasText(request.password())
                ? request.password() : DEFAULT_PASSWORD));
        SysUserEntity saved = userRepository.save(user);
        return detail(saved.getId());
    }

    @Transactional
    public UserResponse update(Long id, UserUpdateRequest request) {
        SysUserEntity user = requireUser(id);
        requireRole(request.roleId());
        // 最后一名可用管理员：不允许停用，也不允许改成非管理员角色
        if (RoleCodes.ADMIN.equals(roleCodeOf(user.getRoleId())) && user.getStatus() == 1
                && (request.status() == 0 || !RoleCodes.ADMIN.equals(roleCodeOf(request.roleId())))) {
            ensureNotLastEnabledAdmin(id);
        }
        user.setRealName(request.realName());
        user.setPhone(request.phone());
        user.setRoleId(request.roleId());
        user.setStatus(request.status());
        userRepository.save(user);
        if (request.status() == 0) {
            tokenService.removeByUserId(id);
        }
        return detail(id);
    }

    @Transactional
    public void resetPassword(Long id, PasswordResetRequest request) {
        SysUserEntity user = requireUser(id);
        user.setPasswordHash(sha256(request.newPassword()));
        userRepository.save(user);
        tokenService.removeByUserId(id);
    }

    @Transactional
    public void delete(Long id, Long operatorId) {
        SysUserEntity user = requireUser(id);
        if (id.equals(operatorId)) {
            throw new BusinessException(400, "不能删除当前登录账号");
        }
        if (RoleCodes.ADMIN.equals(roleCodeOf(user.getRoleId())) && user.getStatus() == 1) {
            ensureNotLastEnabledAdmin(id);
        }
        if (inspectionRepository.countByInspectorId(id) > 0
                || hazardRepository.countByReporterOrHandler(id) > 0
                || aiReportRepository.countByGeneratedBy(id) > 0) {
            throw new BusinessException(409, "该用户存在关联的巡检、隐患或报告数据，不能删除");
        }
        userRepository.deleteById(id);
        tokenService.removeByUserId(id);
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

    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
