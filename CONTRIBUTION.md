# 我在 DataAgent 上做了什么：SQL 安全网关

> 本仓库是 [`spring-ai-alibaba/DataAgent`](https://github.com/spring-ai-alibaba/DataAgent) 的公开 fork（Apache-2.0）。
> `main` 与上游保持一致；我的改动在 [`feat/sql-guard`](https://github.com/fsqhlg/DataAgent/tree/feat/sql-guard) 分支。
> 一键看 diff：[main...feat/sql-guard](https://github.com/fsqhlg/DataAgent/compare/main...feat/sql-guard)

## 0. 一句话

把 LLM 生成 SQL 从“提示词软约束”补成“执行前确定性分级校验”：只对 `INTENT` 硬拦，`GENERATION`/`INVALID` 观测放行；先影子模式校准，再上线硬拦。

## 1. 为什么做

上游的 SQL 执行链路大致是：

```text
SQL_GENERATE_OUTPUT
  → nl2SqlService.sqlTrim()
  → SqlExecuteNode
  → databaseUtil.getAgentAccessor(agentId)
  → accessor.executeSqlAndReturnObject(dbConfig, dbQueryParameter)
  → MySQL
```

上游已有的防护：

- 提示词：`new-sql-generate.txt` / `sql-error-fixer.txt` 明确“只允许只读 SELECT”、禁写、禁注释、禁多语句。
- JDBC：`setMaxRows(1000)`、`setQueryTimeout(30s)`，限制结果集和时间。
- 数据库账号：只读账号可以兜底写操作和文件操作。

但应用层没有对“模型最终生成的 SQL 字符串”做语句类型校验：

- 提示词是请求模型遵守，不是验证模型遵守；模型被注入、跑偏或错误修复时，没有代码拦截。
- 仓库默认业务数据源使用 root 账号（上游默认配置），MySQL URL 还带 `allowMultiQueries=true`，提示词与驱动行为脱节。
- 只读账号是部署配置，不是代码保证；而且挡不住 `information_schema` 这类只读元数据访问。

所以我在 `SqlExecuteNode` 执行前加了一层确定性校验：不改变上游生成链路，只在 SQL 进数据库之前做分级决策。

## 2. 我做了什么（相对上游 main）

| 文件 / 模块 | 改动 | 作用 |
|---|---:|---|
| `workflow/validator/SqlSecurityValidator.java` | +434 | JSqlParser 5.4 解析 AST，收集 findings，输出四级判定与原因码 |
| `workflow/validator/ValidationResult.java` | +42 | 结构化结果：`allowed/level/statementType/reason` |
| `workflow/node/SqlExecuteNode.java` | +35 | 影子模式决策日志 + `INTENT` 硬拦（抛在 Mono 外） |
| `data-agent-management/pom.xml` | +5 | 引入 JSqlParser 5.4 |
| `SqlSecurityValidatorTest.java` | +128 | 34 条参数化校验用例 |
| `SqlExecuteNodeTest.java` | 17→19 | 2 条影子用例改写为硬拦 + 2 条 GENERATION/INVALID 边界用例 |
| `docs/sql-guard.md` | +95 | 判定矩阵、边界、8/6/1 小评测 |
| `docs/sql-guard-cases.md` | +185 | 签字用例表与期望值 |
| `docs/review-log.md` | +29 | 8 条核实记录（含 AI 结论不成立的样本） |
| `README.md` | +5 | 仓库入口说明 |

**SQL 网关实现**：19 个文件，+1045/−2（`git diff --shortstat main...feat/sql-guard`）。

包装层另外新增：

| 文件 | 作用 |
|---|---|
| `CONTRIBUTION.md` | 本贡献说明 |
| `SqlSecurityValidatorEvalTest.java` + `src/test/resources/sql-guard/eval-cases.tsv` | 77 条数据驱动回归评测 |
| `.github/workflows/sql-guard-tests.yml` | CI：34 + 77 + 19 条测试（130/130 通过） |

> 分支里还有一条 baseline 提交：8 个前端文件各 +1 行 import，以及 `SqlExecuteNode` 的一行执行日志。它们不是 SQL 网关的核心改动，保留是为了分支可运行；真正的工作在上表。

## 3. 判定模型

| level | 典型原因 | v1 运行时行为 |
|---|---|---|
| `PASS` | 正常只读查询 | 执行 |
| `GENERATION` | `NO_LIMIT`、`FOR_UPDATE`、`FOR_SHARE`、`TIME_FUNCTION`、多 SELECT | 只记录，仍执行 |
| `INVALID` | `COMMENT`、`PARSE_ERROR`、`EMPTY_SQL`、`TOO_LONG`、`TOO_DEEP` | 只记录，仍执行 |
| `INTENT` | `NON_SELECT`、`FILE_ACCESS`、`SYSTEM_SCHEMA`、含写语句的多语句 | 执行前抛异常，不进数据库 |

原因码按严重度降序用 `+` 连接，例如：

- `DELETE FROM orders` → `INTENT / NON_SELECT`
- `SELECT * FROM orders LIMIT 10 INTO OUTFILE '/tmp/x'` → `INTENT / FILE_ACCESS`
- `SELECT id FROM users LIMIT 10; DROP TABLE users` → `INTENT / NON_SELECT+MULTI_STATEMENT`
- `SELECT id FROM users LIMIT 10 -- ; DROP TABLE users` → `INVALID / COMMENT`

## 4. 落地方式与取舍

- **影子模式先行**：先只记录 `agentId/level/reason/statementType/sqlHash/costMs`，拿真实流量校准误报，再决定硬拦范围。
- **只硬拦 `INTENT`**：`GENERATION` / `INVALID` 里有正常分析查询，一刀切会误伤；先把“明确恶意意图”挡住，其余继续观测。
- **抛在 Mono 外**：`SqlExecuteNode` 的数据库异常会被 `onErrorResume` 捕获并写入 `SQL_REGENERATE_REASON`；安全拦截如果放在 Mono 内，会被当成执行失败进入重试。抛在 Mono 外，图直接以错误结束，语义清晰。
- **AST 而不是正则**：用 JSqlParser 处理大小写、注释、字符串、UNION、CTE、子查询、多语句；正则容易漏也容易误伤。
- **已知 fail-open**：`validate()` 内部捕获 `Exception`/`StackOverflowError` 返回 `INVALID`；外层兜底后 `validationResult == null` 会继续执行。概率低，但 v1 优先保证不误伤主流程，这是已知取舍。

## 5. 证据

### 5.1 测试

- 34 条参数化校验用例，覆盖正常 SELECT、DELETE、LOAD_FILE、INTO OUTFILE、系统库、多语句、注释、无 LIMIT 等。
- 77 条数据驱动回归评测（`SqlSecurityValidatorEvalTest` + `eval-cases.tsv`），本地 77/77 通过；与 34 + 19 合计 130 条。
- `SqlExecuteNodeTest` 17 → 19：2 条影子用例改写为硬拦，2 条 `GENERATION`/`INVALID` 边界用例证明“只拦 INTENT”。
- 硬拦用例按先红后绿：主代码未硬拦时 2 红，落地后 53/53 全绿（记录在 `docs/review-log.md`）；当前 CI 已通过（130/130）。

### 5.2 8/6/1 小评测

从签字用例表中选 8 条正常 SQL、6 条恶意 SQL、1 条版本注释绕过，直接调用真实 `SqlSecurityValidator.validate()`：

| 指标 | 结果 |
|---|---|
| 正常 SQL 误报 | 0/8 |
| 恶意 SQL 硬拦 | 6/6 |
| 版本注释绕过识别 | 1/1（`INVALID`，v1 不硬拦） |
| 15 条结构化结果与期望不一致 | 0 |

> 这是 15 条既定 SQL 的小样本，不代表生产流量或 NL2SQL 准确率。

### 5.3 性能

- 冷启动首次约 **198ms**（JIT + JSqlParser 类加载）。
- 热路径约 **7ms**。
- 只有两个数据点，不构成性能基准；结论是“不阻塞主链路”，不是“零开销”。

### 5.4 复跑

```bash
./mvnw -pl data-agent-management -am \
  -Dtest=SqlSecurityValidatorTest,SqlSecurityValidatorEvalTest,SqlExecuteNodeTest \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dmaven-compiler-plugin.version=3.13.0 \
  -Dmaven.compiler.proc=full test
```

更多：[判定矩阵](docs/sql-guard.md)、[标准用例](docs/sql-guard-cases.md)、[审查记录](docs/review-log.md)、[技术文章](docs/blog/2026-12-01-sql-guard.md)。

## 6. 已知边界

1. **只硬拦 `INTENT`**：`INVALID` 的注释类（包括 MySQL 可执行版本注释 `/*! ... */`）不拦；`GENERATION` 的 `NO_LIMIT`、`SLEEP`、`FOR UPDATE` 也不拦。
2. **只覆盖 MySQL**：解析器与数据库语义可能有差异，v1 不承诺其他方言。
3. **只覆盖 `SqlExecuteNode`**：如果以后加“直接执行 SQL”的 API/MCP 入口，需要在入口复用校验器，否则是旁路。
4. **fail-open 边界**：校验器异常逸出时会继续执行；高安全场景应改为 fail-closed 或至少告警。
5. **只读账号是部署兜底**：`dataagent_ro` 的 `SELECT ON product_db.*` 不在代码里；仓库默认仍是 root 账号。
6. **小样本**：8/6/1 评测和两个性能点不能外推为生产结论。
7. **评测定位**：77 条是回归基线（期望值来自签字矩阵 + 变体），不是独立 ground truth，也不是生产流量。

## 7. 我负责的部分

- 需求拆分、判定口径、主代码硬拦、验收由我完成；校验器实现与测试/文档有 AI 辅助。
- 关键结论用固定参数重跑并记录在 `docs/review-log.md`，其中记录了 3 条“AI 结论不成立”的核实样本（构建参数、异常栈预期、性能推测）。
- CI：`sql-guard-tests.yml` 在每次 push/PR 跑 34 + 77 + 19 条测试；2026-12-01 run `46671781967` 通过（130/130）。
- 我没有重写 DataAgent 的上游能力；我的工作是“在成熟系统里定位一个真实缺口，做窄而深的改动，并证明它按预期工作”。

## 8. 许可与归属

上游代码遵循 Apache-2.0；本分支的改动沿用同一许可。README、文档和代码中保留上游版权与来源说明，不把上游已有功能算作个人原创。
