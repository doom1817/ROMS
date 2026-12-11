package com.reservoir.types.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作日志注解（P3），由 infrastructure 的 OperationLogAspect 在方法成功返回后写入一条记录。
 *
 * <p>只标在应用服务（AppService）的写方法上，不标在 Controller：Controller 层拿不到
 * 业务动作的语义（例如"提交"还是"复核"由状态决定），且日志需与业务同源。
 *
 * <p>targetId 与 detail 的取值方式：
 * <ul>
 *   <li>{@link #targetIdParam()} 指定方法参数名，切面从入参里取目标对象 id；</li>
 *   <li>{@link #targetIdSpel()} 用于 id 来自返回值或需计算时（如 spill 表达式 {@code #result.id}）；</li>
 *   <li>{@link #detail()} 为固定文案；需要记录变更前后值时由业务代码调用
 *       {@code OperationLogContext} 追加，切面读取后合并写入。</li>
 * </ul>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OperationLog {

    /** 业务模块名，直接落到 module 列，例如"隐患""预警" */
    String module();

    /** 动作名，落到 action 列，例如"分派""复核""作废" */
    String action();

    /** 目标类型，落到 target_type 列，例如 HAZARD/WARNING，与 sys_attachment.target_type 口径一致 */
    String targetType() default "";

    /** 目标 id 所在的方法参数名，留空表示不取 */
    String targetIdParam() default "";

    /** 目标 id 的 SpEL 表达式，优先级高于 targetIdParam，可引用 #result */
    String targetIdSpel() default "";

    /** 固定补充说明，写进 detail 前缀；留空则只用业务代码追加的变更摘要 */
    String detail() default "";
}
