package com.reservoir.infrastructure.log;

import com.reservoir.domain.log.adapter.repository.IOperationLogRepository;
import com.reservoir.domain.log.model.entity.OperationLogEntity;
import com.reservoir.types.annotations.OperationLog;
import com.reservoir.types.context.CurrentUser;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.context.OperationLogContext;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;

/**
 * 操作日志切面（P3）。©OperationLog 标注的方法成功返回后写入一条日志。
 *
 * <p>三条硬约束：
 * <ol>
 *   <li><b>日志失败不影响主业务</b>：写库异常在此吞掉并记 warn，绝不上抛；</li>
 *   <li><b>只为成功动作留痕</b>：业务抛异常时不写，避免"改失败了却记了一笔成功"；</li>
 *   <li><b>不记录敏感字段</b>：detail 由业务代码显式追加，切面不反射入参，
 *       密码、Token 等不会被顺带写进日志。</li>
 * </ol>
 */
@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class OperationLogAspect {

    private static final Logger log = LoggerFactory.getLogger(OperationLogAspect.class);
    private static final ParameterNameDiscoverer NAME_DISCOVERER = new DefaultParameterNameDiscoverer();
    private static final ExpressionParser SPEL_PARSER = new SpelExpressionParser();

    private final IOperationLogRepository repository;

    public OperationLogAspect(IOperationLogRepository repository) {
        this.repository = repository;
    }

    @Around("@annotation(operationLog)")
    public Object around(ProceedingJoinPoint joinPoint, OperationLog operationLog) throws Throwable {
        Object result;
        try {
            result = joinPoint.proceed();
        } catch (Throwable ex) {
            // 业务失败不留成功记录；同时清掉本线程残留的摘要，防止污染下一次调用
            OperationLogContext.clear();
            throw ex;
        }
        try {
            write(joinPoint, operationLog, result);
        } catch (Exception ex) {
            log.warn("操作日志写入失败，主业务已成功。module={}, action={}, 原因={}",
                    operationLog.module(), operationLog.action(), ex.getMessage());
        } finally {
            OperationLogContext.clear();
        }
        return result;
    }

    private void write(ProceedingJoinPoint joinPoint, OperationLog annotation, Object result) {
        LoginUser user = CurrentUser.getOrNull();
        if (user == null) {
            // 无登录上下文（如定时任务）不写，日志必须能回答"谁做的"
            return;
        }
        OperationLogEntity entity = new OperationLogEntity();
        entity.setUserId(user.id());
        entity.setUserName(user.realName() == null || user.realName().isBlank()
                ? user.username() : user.realName());
        entity.setModule(annotation.module());
        entity.setAction(annotation.action());
        entity.setTargetType(annotation.targetType().isBlank() ? null : annotation.targetType());
        entity.setTargetId(resolveTargetId(joinPoint, annotation, result));
        entity.setDetail(composeDetail(annotation.detail(), OperationLogContext.drain()));
        entity.setIp(currentIp());
        repository.save(entity);
    }

    /** detail 列上限 500，此处再兜一次底，避免长文案被 MySQL 截断报错 */
    private String composeDetail(String fixed, String changes) {
        String detail;
        if (fixed == null || fixed.isBlank()) {
            detail = changes;
        } else if (changes == null || changes.isBlank()) {
            detail = fixed;
        } else {
            detail = fixed + "：" + changes;
        }
        if (detail != null && detail.length() > 500) {
            detail = detail.substring(0, 500);
        }
        return detail;
    }

    private Long resolveTargetId(ProceedingJoinPoint joinPoint, OperationLog annotation, Object result) {
        if (!annotation.targetIdSpel().isBlank()) {
            return asLong(evaluateSpel(joinPoint, annotation.targetIdSpel(), result));
        }
        if (!annotation.targetIdParam().isBlank()) {
            return asLong(readParam(joinPoint, annotation.targetIdParam()));
        }
        return null;
    }

    /** 按参数名取值；参数名依赖编译期 -parameters（Spring Boot 父 POM 默认开启） */
    private Object readParam(ProceedingJoinPoint joinPoint, String name) {
        Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        String[] names = NAME_DISCOVERER.getParameterNames(method);
        if (names == null) {
            return null;
        }
        Object[] args = joinPoint.getArgs();
        for (int i = 0; i < names.length && i < args.length; i++) {
            if (name.equals(names[i])) {
                return args[i];
            }
        }
        return null;
    }

    private Object evaluateSpel(ProceedingJoinPoint joinPoint, String spel, Object result) {
        Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        Object target = joinPoint.getTarget();
        MethodBasedEvaluationContext context = new MethodBasedEvaluationContext(
                target, method, joinPoint.getArgs(), NAME_DISCOVERER);
        context.setVariable("result", result);
        Expression expression = SPEL_PARSER.parseExpression(spel);
        return expression.getValue(context);
    }

    private Long asLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                int comma = forwarded.indexOf(',');
                String first = comma > 0 ? forwarded.substring(0, comma) : forwarded;
                return trimIp(first.trim());
            }
            return trimIp(request.getRemoteAddr());
        }
        return null;
    }

    private String trimIp(String ip) {
        if (ip == null) {
            return null;
        }
        return ip.length() > 50 ? ip.substring(0, 50) : ip;
    }
}
