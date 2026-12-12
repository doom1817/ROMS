# 水库运行管理系统（DDD 分层重构版）

基于 Spring Boot 3.4.5 + MyBatis-Plus 3.5.12 + MySQL 8 + JDK 21 的中小型山地水库运行管理系统后端。
本仓库为 DDD 分层重构版本，替代原三层架构实现；**接口路径、请求响应字段、权限规则与业务行为保持与旧实现一致**。

## 模块结构

| 模块 | 职责 | 依赖 |
| --- | --- | --- |
| `reservoir-types` | 通用类型：`ApiResponse`、`PageResult`、`BusinessException`、`@RequireRoles`、`LoginUser`/`CurrentUser`、业务字典 `DictEnums` | 无 |
| `reservoir-api` | 对外契约：请求/响应 DTO（纯 record + 校验注解） | types |
| `reservoir-domain` | 领域层：实体、值对象、状态机、领域服务（`WarningRule`）、仓储接口 | types |
| `reservoir-infrastructure` | 基础设施：PO、Mapper、仓储实现（`adapter/repository`，含 PO↔实体转换）、Token 服务、本地文件存储 | domain |
| `reservoir-application` | 应用服务：跨聚合流程编排与事务边界（含 AI 模型调用与趋势/附件配置） | api、domain、infrastructure |
| `reservoir-trigger` | 触发器：Controller、认证/角色拦截器、DTO 转换器 `ApiAssemblers` | api、application |
| `reservoir-app` | 启动与装配：`Application`、Web/MyBatis/OpenAPI 配置 | trigger |

依赖方向严格单向：

```
types ← api ← application ← trigger ← app
          ↖ domain ← infrastructure ↗
```

`domain` 不依赖 Spring Web / MyBatis / api，只声明 `IXxxRepository` 接口，实现由 `infrastructure` 提供。

## 关键设计

- **PO 与领域实体分离**：`infrastructure/dao/po` 只映射数据库列，`domain/*/model/entity` 承载业务不变量；转换在仓储实现内闭合，领域层看不到 MyBatis。
- **应用服务是唯一事务入口**：`@Transactional` 只出现在 `application/service` 的方法上，`trigger` 不写业务判断。
- **状态模式**：隐患四态由 `HazardState` + `HazardStates`（四个状态类）实现，`HazardEntity.transitTo` 统一校验，非法流转返回 400。
- **预警判定下沉**：`WarningRule.evaluate` 为纯领域规则，不依赖 Spring，可独立单元测试。
- **双通道判警**：通道一为阈值越限（`WarningRule`）；通道二为水位趋势提示（`TrendDomainService`，时间衰减加权二次拟合，外推 6h 与警戒水位比对，曲率不显著退化为线性）。趋势提示复用同一 `warning_record` 表与去重规则，实时查询出口 `GET /monitor-data/trend-hint`，落库出口在监测数据保存/修改的同一事务内。
- **身份绑定在服务端**：上报人、巡检人、处理人一律取自 `CurrentUser`，请求体同名字段被忽略。

## 构建与运行

前置：JDK 21、Maven 3.9+、MySQL 8（默认库 `reservoir_management`，账号见 `application.yml`）。

```bash
# 构建（跳过测试）
mvn clean package -DskipTests

# 启动（默认 8080，上下文路径 /api）
java -jar reservoir-app/target/reservoir-app-0.0.1-SNAPSHOT.jar
```

Windows 可直接运行 `start-backend.bat`（已显式设置端口，规避本机 `SERVER__PORT` 环境变量覆盖）。

健康检查：`GET http://localhost:8080/api/health`
接口文档：`http://localhost:8080/api/swagger-ui.html`

## 测试

```bash
mvn test
```

测试使用独立库 `reservoir_management_test`（连接串带 `createDatabaseIfNotExist=true`），
并由 `reservoir-app/src/test/resources/schema-test.sql` 自动建表。共 176 个用例，覆盖：
认证与权限（bcrypt 登录、旧摘要拒绝）、水库/监测/预警联动（含趋势提示落库与去重）、
趋势算法七类序列、设备与维修、巡检与隐患四态闭环（分派/提交/复核/数据范围）、
巡检检查清单与状态推导、预警转隐患（单事务回滚）、乐观锁并发冲突与逻辑作废口径、
操作日志留痕、监测数据 CSV 导入导出、统计与 AI 降级、AI function calling 循环与防幻觉、令牌服务、文件上传。

## 与旧实现的对应

| 旧工程位置 | 新工程位置 |
| --- | --- |
| `controller` | `reservoir-trigger/http` |
| `service` + `service/impl` | `reservoir-application/service`（接口与实现合并为应用服务类） |
| `entity`（`@TableName`） | `reservoir-infrastructure/dao/po`（持久化对象） |
| 领域对象 | `reservoir-domain/*/model/entity` |
| `mapper` | `reservoir-infrastructure/dao/mapper` |
| `dto` | `reservoir-api/dto` |
| `common` / `exception` | `reservoir-types`（异常处理器与 `ResponseWriter` 在 `reservoir-trigger/handler`） |
| `config`（拦截器） | `reservoir-trigger/interceptor` |
| `config`（装配） | `reservoir-app/config` |

## 尚未落地的改进项

`docs/design/改进方案.md` 的实施进度（2026-12-11）：**P0 水位趋势提前提示已落地**（领域算法、
`GET /monitor-data/trend-hint`、落库去重、监测页/看板趋势卡片、对比实验 `test/modules/trend/`）；
**P1 隐患四态闭环已落地**（四态状态机、`/assign` `/submit` `/recheck` 与兼容路由、INSPECTOR
数据范围扩展为上报或被指派、priority/location 字段、前端时间线与逾期标记）；
**P0a 通用附件**的基础设施已具备（`sys_attachment` 表、`/files/upload`、前端上传组件）；
**P1a 安全与并发基线已落地**（bcrypt 替代 SHA-256、四表 `@Version` 乐观锁并发冲突 409、
`POST /{resource}/{id}/void` 逻辑作废及口径排除——列表/统计/趋势/去重；作废暂无前端按钮，
"数据修正留痕（旧值→新值）"随 P3 操作日志表一并实现）；
**P2 预警转隐患已落地**（处置接口扩展 decision 三选、转隐患单事务回填 `hazard_id`/`process_decision`、
无需处理记录原因、旧请求体兼容、前端处置弹窗改造）；
**P3 操作日志已落地**（`@OperationLog` 注解 + AOP 切面，只为成功留痕、不反射入参，`sys_operation_log` 表）；
**P4 监测数据 CSV 导入导出已落地**（模板下载、整批校验失败即回滚、导出与列表同口径）；
**P5 巡检检查清单已落地**（`inspection_item` 表、四类对象各一项、主状态由检查项推导而非手填）；
**P6 AI function calling 已落地**（五个只读数据函数、有界循环最多 4 轮、答案数值逐个与事实池比对，
无出处即降级；明细截断如实回传总数；已接入真实模型联调通过）。P0–P6 全部完成。

## 文档

`docs/` 按用途分为设计、进度、数据库、图示四类，入口见 [`docs/README.md`](docs/README.md)。
常用几份：需求与方案在 `docs/design/`，环境与各阶段实现记录在 `docs/progress/`，
建库用 `docs/database/schema.sql`（存量库升级用同目录 `migrate-demo-db.sql`）。
