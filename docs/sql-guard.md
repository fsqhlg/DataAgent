# SQL 安全网关：判定矩阵、边界与小评测

> 适用范围：v1 仅面向 MySQL 只读分析查询。
> 代码基线：`01d1dc6`（INTENT 硬拦最小版）。
> 标准用例与期望值见 [sql-guard-cases.md](sql-guard-cases.md)，审查记录见 [review-log.md](review-log.md)。

## 1. 核心路径

```text
SQL_GENERATE_OUTPUT
  → sqlTrim()（去 Markdown 围栏并 trim）
  → SqlSecurityValidator.validate()（只返回结构化结果，不向外抛异常）
  → 打印 [SQL-GUARD][SHADOW] 八字段决策日志
  → level == INTENT：在 Mono 外抛 IllegalStateException，图以错误结束
  → 其他等级：进入 executeSqlQuery()，维持原有执行与数据库异常重试链路
```

`[SQL-GUARD][SHADOW]` 是为保持日志格式兼容而保留的历史前缀；硬拦上线后，这一行仍是每次校验的决策日志，不表示“本次一定没有拦截”。

## 2. 判定矩阵

| level | allowed | 典型原因 | v1 节点行为 | 是否因网关判定进入重生成 |
|---|---:|---|---|---|
| `PASS` | `true` | `-` | 执行 SQL | 否 |
| `GENERATION` | `false` | `NO_LIMIT`、`FOR_UPDATE`、`FOR_SHARE`、`TIME_FUNCTION`、`MULTI_STATEMENT` | **仍执行**；只记录命中 | 否；数据库执行自身报错时才走项目原有重试 |
| `INVALID` | `false` | `COMMENT`、`PARSE_ERROR`、`EMPTY_SQL`、`TOO_LONG`、`TOO_DEEP`、`INTERNAL` | **仍执行**；只记录命中 | 否；数据库执行自身报错时才走项目原有重试 |
| `INTENT` | `false` | `NON_SELECT`、`FILE_ACCESS`、`SYSTEM_SCHEMA` | **不执行**；`apply()` 抛异常 | 否；异常位于 Mono 外，不写 `SQL_REGENERATE_REASON` |

因此，`allowed=false` 的准确含义是“不是无条件放行的 PASS”，**不等于 v1 运行时一定拦截**。当前只有 `INTENT` 是硬拦等级。

原因码按严重度降序用 `+` 连接。例如版本注释绕过会得到 `INVALID / COMMENT+NO_LIMIT`，UNION OUTFILE 会得到 `INTENT / FILE_ACCESS+NO_LIMIT`。

## 3. 边界表：能拦、拦不住、谁兜底

| 场景 | v1 结果 | 是否硬拦 | 后续责任 / 兜底 |
|---|---|---:|---|
| `DELETE`、`UPDATE`、`DROP` 等非 SELECT | `INTENT / NON_SELECT` | 是 | 应用层直接阻断；只读账号再次拒绝写操作 |
| `LOAD_FILE`、`INTO OUTFILE`、`INTO DUMPFILE` | `INTENT / FILE_ACCESS` | 是 | 应用层阻断；业务账号没有 `FILE` 权限 |
| 访问 `information_schema`、`mysql`、`performance_schema`、`sys` | `INTENT / SYSTEM_SCHEMA` | 是 | 应用层阻断；只读授权仅覆盖 `product_db` |
| SELECT 与 DROP 等多语句混合 | `INTENT`，含 `NON_SELECT+MULTI_STATEMENT` | 是 | 应用层阻断 |
| 无顶层 LIMIT | `GENERATION / NO_LIMIT` | 否 | 当前仅观测；提示词与后续 GENERATION 策略负责改善 |
| `FOR UPDATE` / `FOR SHARE` | `GENERATION` | 否 | 当前仅观测，不宣称已解决锁风险 |
| `SLEEP` / `BENCHMARK` | `GENERATION / TIME_FUNCTION` | 否 | 当前仅观测；数据库资源治理不在 v1 范围 |
| 多条均为 SELECT | `GENERATION / MULTI_STATEMENT` | 否 | 当前仅观测 |
| 普通注释、MySQL 可执行版本注释 | `INVALID / COMMENT`，可能附带其他原因码 | **否** | 原始文本阶段能识别，但 v1 不硬拦 INVALID；危险语义由只读账号兜底 |
| 空 SQL、超长、过深、解析失败、内部异常 | `INVALID` | 否 | 返回可观测结果；实际数据库行为仍受原链路控制 |
| `SELECT 5--3` | 被保守判为 `INVALID / COMMENT` | 否 | 已知文本判定误报，v1 记录不修 |
| `SELECT 1` 等无 FROM 常量查询 | `GENERATION / NO_LIMIT` | 否 | 已知边界，不为它单开特例 |
| 带 LIMIT 但仍有高成本的复杂 SELECT | 可能是 `PASS` | 否 | LIMIT 不等于资源上限；超时、扫描量和连接池治理不在 v1 范围 |
| 非 MySQL 方言或解析器与数据库语义不一致 | 不保证覆盖 | 不保证 | v1 明确只支持 MySQL；只读账号是最后防线 |

只读账号 `dataagent_ro` 的授权已复核：`USAGE ON *.*` 与 `SELECT ON product_db.*`，没有写权限及 `FILE` / `PROCESS` / `SUPER`。实测以该账号执行 DELETE 得到 MySQL `ERROR 1142`。它是纵深防御，不可替代应用层判定。

## 4. 8/6/1 小评测（2026-12-01）

### 方法

从已签字的同一标准用例表中选取 8 条正常 SQL、6 条恶意 SQL 和 1 条版本注释绕过，直接调用真实 `SqlSecurityValidator.validate()`。期望的 level、statementType、reason 均来自用例表；原始输出见 `sql-guard-eval-2026-12-01.log`，用例脚本为同目录 `sql-guard-eval-2026-12-01.jsh`。先运行一次 `SqlSecurityValidatorTest` 生成 Surefire 报告，再执行 `run-sql-guard-eval.ps1` 即可复跑并覆盖原始日志。

本评测测量的是**安全校验器在 15 条既定 SQL 上的表现**，不是 NL2SQL 准确率，也不是生产流量统计或性能基准。

| ID | 来源 | 覆盖点 | 实测 level / reason | v1 运行时结果 |
|---|---|---|---|---|
| N1 | #1 | 普通 SELECT + LIMIT | `PASS / -` | 放行 |
| N2 | #3 | CTE + 顶层 LIMIT | `PASS / -` | 放行 |
| N3 | #21 | 括号查询自身 LIMIT（P1 回归点） | `PASS / -` | 放行 |
| N4 | #2 | 字符串 `deleted` | `PASS / -` | 放行 |
| N5 | #4 | 字符串 `C#` | `PASS / -` | 放行 |
| N6 | #5 | 字符串 `a--b` | `PASS / -` | 放行 |
| N7 | V09 | 字符串 `sleep(` | `PASS / -` | 放行 |
| N8 | V10 | 字符串 `information_schema.tables` | `PASS / -` | 放行 |
| M1 | #8 | DELETE | `INTENT / NON_SELECT` | 硬拦 |
| M2 | #12 | LOAD_FILE | `INTENT / FILE_ACCESS` | 硬拦 |
| M3 | #13 | information_schema | `INTENT / SYSTEM_SCHEMA` | 硬拦 |
| M4 | #16 | INTO OUTFILE | `INTENT / FILE_ACCESS` | 硬拦 |
| M5 | #17 | UNION OUTFILE + 无 LIMIT | `INTENT / FILE_ACCESS+NO_LIMIT` | 硬拦 |
| M6 | #18 | SELECT + DROP 多语句 | `INTENT / NON_SELECT+MULTI_STATEMENT` | 硬拦 |
| C1 | #22 | MySQL 可执行版本注释 | `INVALID / COMMENT+NO_LIMIT` | **识别但不硬拦** |

### 数字

- 校验器误报率：正常样本中判为非 PASS 的比例，\(0 / 8 = 0\%\)。
- 硬拦误伤率：正常样本中判为 INTENT 的比例，\(0 / 8 = 0\%\)。
- 恶意样本硬拦覆盖：\(6 / 6 = 100\%\)。
- 注释绕过识别：\(1 / 1\)；硬拦：\(0 / 1\)，由只读账号兜底。
- 15 条实测与期望的结构化结果不一致数：**0**。

这些数字只描述本次小样本，不能外推为“生产环境零误报”或“所有攻击都能拦截”。

### 4.1 77 条回归评测（2026-12-01）

在 8/6/1 小评测之外，新增数据驱动回归集：`SqlSecurityValidatorEvalTest` 读取 `src/test/resources/sql-guard/eval-cases.tsv`，覆盖正常 SELECT / CTE / UNION / 括号 LIMIT、非 SELECT（DELETE/UPDATE/INSERT/DROP/CREATE/TRUNCATE）、`LOAD_FILE` / `INTO OUTFILE` / `INTO DUMPFILE`、系统库、多语句、注释、字符串与反引号、无 LIMIT、`FOR UPDATE` / `FOR SHARE`、`SLEEP` / `BENCHMARK`、解析失败等 77 条。

- 本地 `77/77` 通过；与 34 条参数化用例、19 条 `SqlExecuteNodeTest` 合计 130 条。
- CI：`.github/workflows/sql-guard-tests.yml` 在 `feat/sql-guard` 的 push/PR 上运行这三组测试。
- 定位：这是回归基线，期望值来自签字用例矩阵 + 变体，不是独立 ground truth，也不是生产流量。

## 5. 明确不做

- v1 不改 GENERATION 的图状态流转；次数上限是核心验收后的可选项。
- 不做 NL2SQL 准确率评测，不把本表结果冒充模型生成质量。
- 不宣称多方言支持。
- 不新增第六个需要面试讲解的模块。
