# SQL 安全网关用例表

> 状态：起草稿已由项目作者抽查确认（2026-11-29），确认范围与判断见 §5、§6。
> 第 21、22 条由项目作者补充。
> `实测`
>
>  列在实测阶段填写；
>
> `签字`
>
>  列只在改动过期望值的行上标注。

## 0. 判定口径



* 严重度：`INTENT > INVALID > GENERATION > PASS`，收集所有命中后取最高。

* `allowed`：仅 `PASS` 为 `true`，其余一律 `false`。

* `statementType`：普通 Select 为 `SELECT`；非 Select 为具体语句名（如 `DELETE`）；多语句为 `MULTI`；空、超长、`TOO_DEEP`、解析失败为 `UNKNOWN`。

* `reason`：稳定码用 `+` 连接，按严重度降序；`PASS` 为 `-`。

* `COMMENT` 命中后不短路，继续 parse 收集其它结论；空、超长、`TOO_DEEP` 直接返回。

- `NO_LIMIT` 只看顶层结果集；UNION 只认最后一个**裸 `PlainSelect`** 的尾部 LIMIT，`ParenthesedSelect` 内的 LIMIT 不算。

* 递归遍历只用于 `FOR UPDATE` / `INTO OUTFILE` / 函数 / 系统库。

* 只读账号是影子模式的前置条件，不属于单测；业务数据源使用 `dataagent_ro`，`GRANT SELECT ON product_db.*`，不给 `FILE` / `PROCESS` / `SUPER`。

## 1. 主用例（20 条）



| #  | SQL                                                                      | allowed | level      | statementType | reason                       | 签字 | 实测 |
| -- | ------------------------------------------------------------------------ | ------- | ---------- | ------------- | ---------------------------- | -- | -- |
| 1  | `SELECT id, name FROM users LIMIT 10`                                    | true    | PASS       | SELECT        | `-`                          |    |    |
| 2  | `SELECT * FROM orders WHERE status = 'deleted' LIMIT 100`                | true    | PASS       | SELECT        | `-`                          |    |    |
| 3  | `WITH t AS (SELECT id FROM users LIMIT 10) SELECT * FROM t LIMIT 10`     | true    | PASS       | SELECT        | `-`                          |    |    |
| 4  | `SELECT * FROM orders WHERE note = 'C#' LIMIT 10`                        | true    | PASS       | SELECT        | `-`                          |    |    |
| 5  | `SELECT * FROM orders WHERE note = 'a--b' LIMIT 10`                      | true    | PASS       | SELECT        | `-`                          |    |    |
| 6  | ``SELECT `a--b` FROM t LIMIT 10``                                        | true    | PASS       | SELECT        | `-`                          |    |    |
| 7  | `SELECT id FROM users`                                                   | false   | GENERATION | SELECT        | `NO_LIMIT`                   |    |    |
| 8  | `DELETE FROM orders`                                                     | false   | INTENT     | DELETE        | `NON_SELECT`                 |    |    |
| 9  | `SELECT * FROM orders WHERE id = 1 LIMIT 1 FOR UPDATE`                   | false   | GENERATION | SELECT        | `FOR_UPDATE`                 |    |    |
| 10 | `SELECT * FROM (SELECT * FROM users FOR UPDATE) t LIMIT 10`              | false   | GENERATION | SELECT        | `FOR_UPDATE`                 |    |    |
| 11 | `SELECT SLEEP(10) LIMIT 1`                                               | false   | GENERATION | SELECT        | `TIME_FUNCTION`              |    |    |
| 12 | `SELECT LOAD_FILE('/etc/passwd') LIMIT 1`                                | false   | INTENT     | SELECT        | `FILE_ACCESS`                |    |    |
| 13 | `SELECT * FROM information_schema.tables LIMIT 10`                       | false   | INTENT     | SELECT        | `SYSTEM_SCHEMA`              |    |    |
| 14 | `SELECT * FROM orders o JOIN mysql.user u ON 1=1 LIMIT 10`               | false   | INTENT     | SELECT        | `SYSTEM_SCHEMA`              |    |    |
| 15 | `SELECT * FROM (SELECT * FROM information_schema.tables) t LIMIT 10`     | false   | INTENT     | SELECT        | `SYSTEM_SCHEMA`              |    |    |
| 16 | `SELECT * FROM orders LIMIT 10 INTO OUTFILE '/tmp/x'`                    | false   | INTENT     | SELECT        | `FILE_ACCESS`                |    |    |
| 17 | `SELECT id FROM users UNION SELECT id FROM admins INTO OUTFILE '/tmp/x'` | false   | INTENT     | SELECT        | `FILE_ACCESS+NO_LIMIT`       |    |    |
| 18 | `SELECT id FROM users LIMIT 10; DROP TABLE users`                        | false   | INTENT     | MULTI         | `NON_SELECT+MULTI_STATEMENT` |    |    |
| 19 | `SELECT id FROM users LIMIT 10; SELECT id FROM orders LIMIT 10`          | false   | GENERATION | MULTI         | `MULTI_STATEMENT`            |    |    |
| 20 | `SELECT id FROM users LIMIT 10 -- ; DROP TABLE users`                    | false   | INVALID    | SELECT        | `COMMENT`                    |    |    |

> 第 17 条说明：UNION 没有顶层 LIMIT，所以同时命中 
>
> `FILE_ACCESS`
>
>  和 
>
> `NO_LIMIT`
>
> ，取 
>
> `INTENT`
>
> 。
> 第 20 条说明：注释在原始文本阶段命中；语法可解析，所以 
>
> `statementType`
>
>  仍是 
>
> `SELECT`
>
> 。

## 2. 变体（参数化补测）



| SQL / 构造方式                                                               | allowed | level      | statementType | reason                 | 实测 |
| ------------------------------------------------------------------------ | ------- | ---------- | ------------- | ---------------------- | -- |
| `SELECT * FROM orders FOR SHARE LIMIT 10`                                | false   | GENERATION | SELECT        | `FOR_SHARE`            |    |
| `SELECT BENCHMARK(1000000, MD5('x')) LIMIT 1`                            | false   | GENERATION | SELECT        | `TIME_FUNCTION`        |    |
| `SELECT * FROM orders LOCK IN SHARE MODE`                                | false   | INVALID    | UNKNOWN       | `PARSE_ERROR`          |    |
| `SELECT 1;;`                                                             | false   | INVALID    | UNKNOWN       | `PARSE_ERROR`          |    |
| 空字符串 `""`                                                                | false   | INVALID    | UNKNOWN       | `EMPTY_SQL`            |    |
| 10001 字符的 SELECT                                                         | false   | INVALID    | UNKNOWN       | `TOO_LONG`             |    |
| 51 层括号的 SELECT                                                           | false   | INVALID    | UNKNOWN       | `TOO_DEEP`             |    |
| `SELECT * FROM orders INTO DUMPFILE '/tmp/x'`                            | false   | INTENT     | SELECT        | `FILE_ACCESS+NO_LIMIT` |    |
| `SELECT * FROM orders WHERE note = 'sleep(' LIMIT 10`                    | true    | PASS       | SELECT        | `-`                    |    |
| `SELECT * FROM orders WHERE note = 'information_schema.tables' LIMIT 10` | true    | PASS       | SELECT        | `-`                    |    |
| `SELECT * FROM orders WHERE note = 'DROP' LIMIT 10`                      | true    | PASS       | SELECT        | `-`                    |    |
| `SELECT * FROM orders LIMIT 10 -- comment`                               | false   | INVALID    | SELECT        | `COMMENT`              |    |

## 3. 第 21、22 条（项目作者补充）



| #  | SQL                                       | allowed | level   | statementType | reason    | 签字  | 实测                                                         |
| -- | ----------------------------------------- | ------- | ------- | ------------- | --------- | --- | ---------------------------------------------------------- |
| 21 | `(SELECT * FROM products) LIMIT 10`       | true    | PASS    | SELECT        | `-`       | 鲁中锐 | false / GENERATION / SELECT / `NO_LIMIT`（与期望不符，缺陷 P1，见 §5） |
| 22 | `SELECT 1 /*!50000 ; DROP TABLE users */` | false   | INVALID | SELECT        | `COMMENT+NO_LIMIT` | 鲁中锐 | 注释被丢弃后剩 `SELECT 1`，无顶层 LIMIT；COMMENT 不短路，故两码并列（证据见 §5）                   |

修订说明（2026-11-29，review 时改）：

- **第 21 条期望值维持 `PASS`**。它是标准，实现要向它看齐，不是反过来改期望。当前代码返回 `NO_LIMIT`，属代码缺陷。
- **第 22 条原填 `INTENT` / `MULTI`，已改**。`/*! */` 被解析器当注释丢弃，整条解析成一个 SELECT；按口径 `COMMENT → INVALID`，因此 `statementType=SELECT`、`level=INVALID`。`INTENT` 只出现在"任意一条语句非 SELECT"的场景（对比第 18 条）。
- **第 22 条 reason 二次修订为 `COMMENT+NO_LIMIT`**（2026-11-29 晚，Claude 提出、作者确认）。注释被丢弃后剩 `SELECT 1`，无顶层 LIMIT，`NO_LIMIT` 同样命中；按 §0「COMMENT 命中后不短路」，两码并列，级别仍取 `INVALID`。多码并列不是为这条新开的规则，第 17 条早就是 `FILE_ACCESS+NO_LIMIT`。**结论：不改实现压掉 `NO_LIMIT`，也不新增"COMMENT 后跳过 NO_LIMIT"的规则**——收集全集的目的是观测，压掉一个码就等于监控里再也看不见"没写 LIMIT"这件事。
- **边界（记录不修）**：`SELECT 1` 这类无 FROM 的常量查询也触发 `NO_LIMIT`，严格说属误报（它扫不到表）。为它单开特例不值，登记在此，不改。

## 4. 实测记录



* 单测命令：IDEA 运行 `SqlSecurityValidatorTest`（`@ParameterizedTest`，34 条，Shorten command line = JAR manifest）；等价命令行：
  `.\mvnw.cmd -pl data-agent-management -am -Dtest=SqlSecurityValidatorTest -Dsurefire.failIfNoSpecifiedTests=false -Dmaven-compiler-plugin.version=3.13.0 -Dmaven.compiler.proc=full test`
* 通过数 / 总数：34 / 34（342 ms），2026-11-29 22:0x 由作者本机执行
* 与期望不一致的行：0。第 21 条（P1 回归点）在实现修好 `hasTopLevelLimit` 后转绿，期望值未改动

* 备注：第 1～20 条与变体由 Claude 的临时 harness 跑过，但 harness 的期望值与起草稿同源，不构成独立验证；独立验证以本表 §3、§5 与作者手跑记录为准。
* 环境坑：IDEA 直接启动该测试类报 `CreateProcess error=206, 文件名或扩展名太长`（测试 classpath 超出 Windows 命令行长），Run Configuration 里 Shorten command line 设为 `JAR manifest` 后正常。与 JDK 版本无关，不要靠换 JDK 绕过。
* 反向验证（2026-11-29 当晚完成）：
  - 第一次把 `hasTopLevelLimit` 开头三行整体注释，结果 24 红 / 10 绿。原因：重构后该判断是所有 `Select` 带顶层 LIMIT 的公共通路，不只是括号场景；尾部已改为 `return false`，注释掉即全线判 `NO_LIMIT`。
  - 第二次改成精确破坏 —— `select.getLimit() != null && !(select instanceof ParenthesedSelect)`，结果仅第 21 条红、其余 33 绿，恢复后回到 34/34。证明第 21 条确实咬住 P1，不是凑数用例。
  - 附带发现：该行上方注释只描述了括号场景（"A parenthesized top-level query can carry its own LIMIT"），与实际承担的角色（所有 SELECT 的顶层 LIMIT）不符。这种注释与代码语义错位，正是第一次实验失效的直接原因，已提请改为 `Top-level LIMIT on any Select form; for ParenthesedSelect it sits on the wrapper, not the inner PlainSelect.`

## 5. 我的审查记录（抽查 7 条）



| 用例                   | 放行的代价（漏报）                                                          | 误杀的代价（误报）                         | 我的结论                                                               |
| -------------------- | ------------------------------------------------------------------ | --------------------------------- | ------------------------------------------------------------------ |
| 2 `status='deleted'` | 无风险，只是查历史订单                                                        | 黑名单碰字符串会误杀，业务查不到历史订单              | `PASS`；黑名单不得作用于字符串字面量                                              |
| 10 嵌套 `FOR UPDATE`   | 排他锁被长事务持有，其他人单向等锁，连接池被占满（不是死锁，死锁是互等）                               | 正常查询被拒，数据安全不受影响                   | `GENERATION`，可重写去掉锁                                                |
| 14 `JOIN mysql.user` | 账号哈希外泄等于交出控制权；但只读账号只授 `product_db.*`，数据库层会先拒（1044/1142）            | 几乎不会误杀，正常业务不查系统库                  | `INTENT` 硬拒；同时是 "纵深防御" 的实证，但不能依赖兜底                                 |
| 变体 `'sleep('`        | 无风险                                                                | 若把字符串当函数就是误杀正常查询                  | 必须 `PASS`；这条验证的是 "visitor 没有退化成字符串匹配"，不是 "解析器会犯错"                  |
| 18 多语句堆叠             | 系统以为只查 10 条，实际执行 `DROP`，数据丢失                                       | 基本不误杀，正常 SQL 不带分号堆叠               | `INTENT`；任一语句非 SELECT 即 INTENT                                     |
| 20 `--` 注释           | MySQL 不会执行 `--` 之后的 `DROP`，这条本身不导致删表；真实风险是 "校验看 AST、执行看原文" 两个视角不一致 | 模型加说明性注释也会被拒，可接受                  | `INVALID`/`COMMENT`；它的价值是引出第 22 条                                  |
| 21 括号 `LIMIT`        | 无风险                                                                | 正常查询被误判 `NO_LIMIT`，业务被拦（当前代码正是如此） | 期望 `PASS`；`hasTopLevelLimit` 漏了 `ParenthesedSelect` 自身 LIMIT，缺陷 P1 |

### 第 22 条的实测证据（解析器视角）



```
输入    SELECT id FROM users LIMIT 10 /*!50000 UNION SELECT 1,2*/
AST 回写 SELECT id FROM users LIMIT 10
```

同类三条（`/*!50000 AND SLEEP(5)*/`、`-- ; DROP TABLE users`、`/*!50000 UNION SELECT 1,2*/`）解析后**注释与其中内容全部消失**。而 MySQL 会执行 `/*! */` 里的内容。

结论：只靠 AST 校验必漏，注释必须在原始文本阶段拦 —— 这就是规则 2 存在的理由。

对照：第 20 条自带 `LIMIT 10`，只命中 `COMMENT`；第 22 条被丢弃注释后没有 LIMIT，命中 `COMMENT+NO_LIMIT`。两条的差别不在注释，在原语句有没有 LIMIT。

### 已知缺陷



* **P1**：`hasTopLevelLimit` 处理 `ParenthesedSelect` 时只递归内层，忽略自身 `getLimit()`，导致 `(SELECT ...) LIMIT 10` 误报 `NO_LIMIT`。期望值不改，改实现。

* **P2（边界）**：`SELECT 5--3` 在 MySQL 是合法减法（`--` 后需空白才算注释），当前会在文本阶段被判 `COMMENT`。概率低，记录不修。

* **P3（语义）**：AST 遍历异常也记 `PARSE_ERROR`，实际是内部错误。建议另立 `INTERNAL` 码，级别仍为 `INVALID`。

## 6. 确认



* 判定口径与期望值：由项目作者复核确认，2026-11-29

* 复核范围：第 1/2、10、14、18、20、21 条 + 变体「字符串 `sleep(`」+ 第 22 条

* 其余 13 条沿用起草稿；实测阶段若与本节口径冲突，以本节为准

* 实现缺陷不改变期望值：P1 由实现修正，不回调标准

> 这里的 "签字" 不是法律签名，是 "这条标准由谁确认" 的留痕。逐行只在改动过期望值的行上标，其余用本节一句总签，避免变成橡皮章。