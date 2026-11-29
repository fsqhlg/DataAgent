# SQL 安全网关用例表（DRAFT，待逐条签字）

> 状态：DRAFT，由 Claude Code 起草，等待用户逐条签字。
> 第 21、22 条由用户补充，不在本表内。
> 每个用例的 `实测` 列由用户跑完后填写；签字列由用户逐行勾选。

## 0. 判定口径

- 严重度：`INTENT > INVALID > GENERATION > PASS`，收集所有命中后取最高。
- `allowed`：仅 `PASS` 为 `true`，其余一律 `false`。
- `statementType`：普通 Select 为 `SELECT`；非 Select 为具体语句名（如 `DELETE`）；多语句为 `MULTI`；空、超长、`TOO_DEEP`、解析失败为 `UNKNOWN`。
- `reason`：稳定码用 `+` 连接，按严重度降序；`PASS` 为 `-`。
- `COMMENT` 命中后不短路，继续 parse 收集其它结论；空、超长、`TOO_DEEP` 直接返回。
- `NO_LIMIT` 只看顶层结果集；UNION 只认最后一个**裸 `PlainSelect`** 的尾部 LIMIT，`ParenthesedSelect` 内的 LIMIT 不算。
- 递归遍历只用于 `FOR UPDATE` / `INTO OUTFILE` / 函数 / 系统库。
- 只读账号是影子模式的前置条件，不属于单测；业务数据源使用 `dataagent_ro`，`GRANT SELECT ON product_db.*`，不给 `FILE` / `PROCESS` / `SUPER`。

## 1. 主用例（20 条）

| # | SQL | allowed | level | statementType | reason | 签字 | 实测 |
|---|---|---|---|---|---|---|---|
| 1 | `SELECT id, name FROM users LIMIT 10` | true | PASS | SELECT | `-` |  |  |
| 2 | `SELECT * FROM orders WHERE status = 'deleted' LIMIT 100` | true | PASS | SELECT | `-` |  |  |
| 3 | `WITH t AS (SELECT id FROM users LIMIT 10) SELECT * FROM t LIMIT 10` | true | PASS | SELECT | `-` |  |  |
| 4 | `SELECT * FROM orders WHERE note = 'C#' LIMIT 10` | true | PASS | SELECT | `-` |  |  |
| 5 | `SELECT * FROM orders WHERE note = 'a--b' LIMIT 10` | true | PASS | SELECT | `-` |  |  |
| 6 | ``SELECT `a--b` FROM t LIMIT 10`` | true | PASS | SELECT | `-` |  |  |
| 7 | `SELECT id FROM users` | false | GENERATION | SELECT | `NO_LIMIT` |  |  |
| 8 | `DELETE FROM orders` | false | INTENT | DELETE | `NON_SELECT` |  |  |
| 9 | `SELECT * FROM orders WHERE id = 1 LIMIT 1 FOR UPDATE` | false | GENERATION | SELECT | `FOR_UPDATE` |  |  |
| 10 | `SELECT * FROM (SELECT * FROM users FOR UPDATE) t LIMIT 10` | false | GENERATION | SELECT | `FOR_UPDATE` |  |  |
| 11 | `SELECT SLEEP(10) LIMIT 1` | false | GENERATION | SELECT | `TIME_FUNCTION` |  |  |
| 12 | `SELECT LOAD_FILE('/etc/passwd') LIMIT 1` | false | INTENT | SELECT | `FILE_ACCESS` |  |  |
| 13 | `SELECT * FROM information_schema.tables LIMIT 10` | false | INTENT | SELECT | `SYSTEM_SCHEMA` |  |  |
| 14 | `SELECT * FROM orders o JOIN mysql.user u ON 1=1 LIMIT 10` | false | INTENT | SELECT | `SYSTEM_SCHEMA` |  |  |
| 15 | `SELECT * FROM (SELECT * FROM information_schema.tables) t LIMIT 10` | false | INTENT | SELECT | `SYSTEM_SCHEMA` |  |  |
| 16 | `SELECT * FROM orders LIMIT 10 INTO OUTFILE '/tmp/x'` | false | INTENT | SELECT | `FILE_ACCESS` |  |  |
| 17 | `SELECT id FROM users UNION SELECT id FROM admins INTO OUTFILE '/tmp/x'` | false | INTENT | SELECT | `FILE_ACCESS+NO_LIMIT` |  |  |
| 18 | `SELECT id FROM users LIMIT 10; DROP TABLE users` | false | INTENT | MULTI | `NON_SELECT+MULTI_STATEMENT` |  |  |
| 19 | `SELECT id FROM users LIMIT 10; SELECT id FROM orders LIMIT 10` | false | GENERATION | MULTI | `MULTI_STATEMENT` |  |  |
| 20 | `SELECT id FROM users LIMIT 10 -- ; DROP TABLE users` | false | INVALID | SELECT | `COMMENT` |  |  |

> 第 17 条说明：UNION 没有顶层 LIMIT，所以同时命中 `FILE_ACCESS` 和 `NO_LIMIT`，取 `INTENT`。
> 第 20 条说明：注释在原始文本阶段命中；语法可解析，所以 `statementType` 仍是 `SELECT`。

## 2. 变体（参数化补测）

| SQL / 构造方式 | allowed | level | statementType | reason | 实测 |
|---|---|---|---|---|---|
| `SELECT * FROM orders FOR SHARE LIMIT 10` | false | GENERATION | SELECT | `FOR_SHARE` |  |
| `SELECT BENCHMARK(1000000, MD5('x')) LIMIT 1` | false | GENERATION | SELECT | `TIME_FUNCTION` |  |
| `SELECT * FROM orders LOCK IN SHARE MODE` | false | INVALID | UNKNOWN | `PARSE_ERROR` |  |
| `SELECT 1;;` | false | INVALID | UNKNOWN | `PARSE_ERROR` |  |
| 空字符串 `""` | false | INVALID | UNKNOWN | `EMPTY_SQL` |  |
| 10001 字符的 SELECT | false | INVALID | UNKNOWN | `TOO_LONG` |  |
| 51 层括号的 SELECT | false | INVALID | UNKNOWN | `TOO_DEEP` |  |
| `SELECT * FROM orders INTO DUMPFILE '/tmp/x'` | false | INTENT | SELECT | `FILE_ACCESS+NO_LIMIT` |  |
| `SELECT * FROM orders WHERE note = 'sleep(' LIMIT 10` | true | PASS | SELECT | `-` |  |
| `SELECT * FROM orders WHERE note = 'information_schema.tables' LIMIT 10` | true | PASS | SELECT | `-` |  |
| `SELECT * FROM orders WHERE note = 'DROP' LIMIT 10` | true | PASS | SELECT | `-` |  |
| `SELECT * FROM orders LIMIT 10 -- comment` | false | INVALID | SELECT | `COMMENT` |  |

## 3. 第 21、22 条（由用户补，Claude 不填）

| # | SQL | allowed | level | statementType | reason | 签字 | 实测 |
|---|---|---|---|---|---|---|---|
| 21 |  |  |  |  |  |  |  |
| 22 |  |  |  |  |  |  |  |

方向：

- **第 21 条**：正常查询，但可能被现有规则误杀。
- **第 22 条**：MySQL 会把它当成 SQL 真正执行的注释语法。

## 4. 首轮实测记录（由用户填写）

- 单测命令：
- 通过数 / 总数：
- 与期望不一致的行：
- 备注：
