# 水库运行管理系统（DDD 分层重构版）

基于 Spring Boot 3.4.5 + MyBatis-Plus 3.5.12 + MySQL 8 + JDK 21 的中小型山地水库运行管理系统后端。
本仓库为 DDD 分层重构版本，替代原三层架构实现；**接口路径、请求响应字段、权限规则与业务行为保持与旧实现一致**。

## 模块结构

| 模块 | 职责 | 依赖 |
| --- | --- | --- |
| `reservoir-types` | 通用类型：`ApiResponse`、`PageResult`、`BusinessException`、`@RequireRoles`、`LoginUser`/`CurrentUser`、业务字典 `DictEnums` | 无 |
| `reservoir-api` | 对外契约：请求/响应 DTO（纯 record + 校验注解） | types |
| `reservoir-domain` | 领域层：实体、值对象、状态机、领域服务（`WarningRule`）、仓储接口 | types |
| `reservoir-infrastructure` | 基础设施：PO、Mapper、仓储实现（含 PO↔实体转换）、Token 服务、AI 网关闭合 | domain |
| `reservoir-application` | 应用服务：跨聚合流程编排与事务边界 | api、domain、infrastructure |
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
并由 `reservoir-app/src/test/resources/schema-test.sql` 自动建表。共 56 个用例，覆盖：
认证与权限、水库/监测/预警联动、设备与维修、巡检与隐患流转、统计与 AI 降级、令牌服务。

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

`docs/改进方案.md` 中的 P0–P6（水位趋势提示、隐患四态完整闭环、预警转隐患、操作日志、
CSV 导入导出、智能问答 function calling、通用附件）属于后续功能开发，当前重构版**保持旧行为**，
相关数据库列（`version`、`voided`、`assignee_id`、`location` 等）与新表尚未创建。
`domain` 层已预留对应字段与状态，落地时随 `schema.sql` 一并补齐即可。
