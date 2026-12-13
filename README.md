# 水库运行管理系统（ROMS）

面向中小型山地水库的运行管理平台，覆盖水库基础信息、实时监测、预警处置、设备维护、巡检与隐患闭环、统计看板和智能问答。系统采用前后端分离架构，后端按 DDD 分为七个 Maven 模块，前端基于 Vue 3 + Element Plus。

内置三类角色：系统管理员负责用户与权限维护，水库管理员负责监测、设备、预警与统计，巡检人员负责填写巡检、上报隐患并查看处理结果。

## 功能特性

| 模块 | 主要能力 |
| --- | --- |
| 认证与权限 | 登录/登出（含审计留痕）、连续失败防暴力破解锁定（`429`）、当前用户查询、用户增删改查与启停、角色分配与三岗权限矩阵；三类角色接口级鉴权，bcrypt 口令校验，`sys_user_token` MySQL 持久化令牌（服务重启不丢会话，改角色/停用/重置密码即时吊销、定时清理过期会话） |
| 水库基础信息 | 水库台账分页与关键字检索、增删改查；支持正常蓄水位/警戒水位/保证水位递进校验；六类关联数据存在时禁止删除（409） |
| 监测与预警 | 监测数据分页筛选与增删改查、中文归类 CSV 模板导入导出（按水库归类排序并附只读监测状态，支持导出→修改→导回）；支持二级水位阈值（警戒/保证水位）与冷却窗口持续越限折叠（累加 `triggerCount`）；水位趋势提前提示（加权拟合外推 6 小时，按风险分级达标才落库）；预警处置支持转隐患 |
| 设备与维修 | 设备台账、状态筛选、详情；维修记录子资源分页与登记，登记时联动最近维护日期 |
| 巡检与隐患 | 巡检记录与检查清单（四类工程分区、结果推导主状态、按分区单次聚合查询 `GET /inspections/by-zone`），异常巡检支持一键转隐患；隐患四态闭环：上报 → 分派 → 提交 → 复核，含来源溯源（手工/预警/巡检）、优先级、位置、期限、时间线与逾期标记；INSPECTOR 仅可见本人上报或被指派的数据 |
| 统计与工作台 | 总览指标（水库数、监测量、未处理预警/隐患、设备状态）、支持可选/全时段范围的趋势序列（`GET /statistics/trend`，超 1000 点显式保护），以及角色驱动的个人待办工作台聚合（`GET /workbench/todos`） |
| AI 辅助 | 运行报告按日报（1 天）/周报（7 天）/月报（30 天）真实窗口聚合运行快照并支持本地降级；智能问答基于 7 个只读 function calling 函数覆盖全业务域，答案数值逐项核对出处，无出处即降级 |
| 审计与并发 | `@OperationLog` 切面（事务外层隔离）记录关键业务与认证操作；四表 `@Version` 乐观锁前后端端到端透传（冲突返回 409）；逻辑作废统一排除；定时回收孤儿 `PENDING` 附件 |

## 技术栈

| 层次 | 选型 |
| --- | --- |
| 前端 | Vue 3、Vite 6、Element Plus、Pinia、Vue Router、Axios、ECharts |
| 后端 | Java 21、Spring Boot 3.4.5、MyBatis-Plus 3.5.12、springdoc-openapi |
| 数据库 | MySQL 8.0 |
| 测试 | JUnit 5、Spring Boot Test、Mockito（206 个用例） |
| 构建 | Maven 3.9+、npm |

## 系统架构

七个 Maven 模块，依赖方向严格单向：

```
types ← api ← application ← trigger ← app
          ↖ domain ← infrastructure ↗
```

| 模块 | 职责 |
| --- | --- |
| `reservoir-types` | 通用类型：`ApiResponse`、`PageResult`、`BusinessException`、`@RequireRoles`、登录上下文、业务字典 |
| `reservoir-api` | 对外契约：请求/响应 DTO（record + 校验注解） |
| `reservoir-domain` | 领域层：实体、值对象、状态机、领域服务（`WarningRule`、`TrendDomainService`）、仓储接口 |
| `reservoir-infrastructure` | 基础设施：PO、Mapper、仓储实现、Token 服务、AI 对话 HTTP 网关、本地文件存储、操作日志切面 |
| `reservoir-application` | 应用服务：跨聚合流程编排与事务边界，包含 AI/趋势配置装配 |
| `reservoir-trigger` | 触发器：Controller、认证/角色拦截器、DTO 转换器、统一异常处理 |
| `reservoir-app` | 启动与装配：`Application`、Web/MyBatis/OpenAPI 配置 |

关键设计：

- **PO 与领域实体分离**：`infrastructure/dao/po` 只映射数据库列，`domain/*/model/entity` 承载业务不变量，转换在仓储实现内闭合。
- **应用服务是唯一事务入口**：`@Transactional` 只出现在 `application/service`，Controller 不写业务判断。
- **领域规则可独立测试**：隐患四态由状态机统一校验；预警判定与趋势算法为纯领域逻辑，不依赖框架。
- **身份服务端绑定**：上报人、巡检人、处理人一律取自登录上下文，请求体同名字段被忽略。

## 快速开始

前置环境：JDK 21、Maven 3.9+、MySQL 8.0+、Node.js 18+。

```bash
# 1. 建库（新建库用 schema.sql；存量库用 migrate-demo-db.sql）
mysql -uroot -p --default-character-set=utf8mb4 < docs/database/schema.sql

# 2. 后端：按本机情况调整 application.yml 后启动
mvn clean package -DskipTests
java -jar reservoir-app/target/reservoir-app-0.0.1-SNAPSHOT.jar

# 3. 前端
cd frontend && npm install && npm run dev
```

后端默认端口 8080、上下文路径 `/api`；前端开发服务器端口 5173，`/api` 请求代理到后端。

- 健康检查：<http://localhost:8080/api/health>
- 接口文档：<http://localhost:8080/api/swagger-ui.html>
- 前端页面：<http://localhost:5173>

Windows 环境可直接运行 `start-backend.bat` 启动后端。演示账号与口令见本地 `application.yml` 与 `docs/database/schema.sql`，不要将本机配置提交到仓库。

## 测试

```bash
mvn test
```

测试使用独立库 `reservoir_management_test`，由 `reservoir-app/src/test/resources/schema-test.sql` 自动建表。206 个用例覆盖认证与权限（含持久化令牌与登录防爆破锁定）、监测预警联动与二级阈值冷却折叠、趋势算法与风险分级、设备维修、巡检分区查询与转隐患、隐患四态闭环、个人工作台待办、中文归类 CSV 导入导出、端到端乐观锁与逻辑作废、操作日志与定时清理、AI 周期报告与 7 函数问答防幻觉。

前端构建：

```bash
cd frontend && npm run build
```

## 目录结构

```
.
├── frontend/                 前端源码（Vue 3 + Vite）
├── reservoir-types/          通用类型与字典
├── reservoir-api/            请求/响应契约
├── reservoir-domain/         领域实体、值对象、领域服务
├── reservoir-infrastructure/ 持久化与外部能力适配
├── reservoir-application/    应用服务与事务编排
├── reservoir-trigger/        Controller、拦截器、异常处理
├── reservoir-app/            启动与装配
├── docs/                     设计、进度、数据库脚本与图示
└── start-backend.bat         Windows 启动脚本
```

## 文档

`docs/` 按用途分为四类，入口见 [docs/README.md](docs/README.md)：

- `docs/design/`：需求规格、架构设计、后端设计、改进方案
- `docs/progress/`：环境说明与逐阶段开发记录
- `docs/database/`：建库脚本、演示数据、存量库升级脚本
- `docs/diagram/`：软件模型图（纵版与横版）

## 许可

MIT License，详见 [LICENSE](LICENSE)。
