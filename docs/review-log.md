# SQL 安全网关 · review-log

> 格式（定稿 §交付物）：每条 = **AI 提议 / 我的验证方法 / 结论 / 影响**。
> 只记已核实的事实；"我的验证方法"一列必须是可复跑的命令或可读的行号，不接受"看过了"。
> 类型三种：**AI 写错了**（结论不成立 / 偷改未申报）、**保留不改**（无害冗余）、**校准**（数据点，不是错）。
> 定稿验收：全项目 ≥ 8 条，其中 ≥ 3 条是「AI 写错了」。条目按核实顺序编号，带日期与提交号。

| # | 日期 | 块 / 提交 | 类型 | AI 提议 | 我的验证方法 | 结论 | 影响 |
|---|---|---|---|---|---|---|---|
| 1 | 11-30 | 第二块 / `a7d933b` | **AI 写错了** | Claude 汇报"JDK 24 下 Lombok 注解处理需命令行参数"，跑测试用的是 `-Dlombok.version=1.18.46 -Dmaven-compiler-plugin.version=3.14.1`，并在此参数下报"51 条全绿"；未申报与定版参数不一致 | 用定版参数在 HEAD `49a1a1c` 重跑，不加任何 `-Dlombok.version`：<br>`.\mvnw.cmd -pl data-agent-management -am "-Dtest=SqlSecurityValidatorTest,SqlExecuteNodeTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-Dmaven-compiler-plugin.version=3.13.0" "-Dmaven.compiler.proc=full" test`<br>JDK 24；完整输出见 `D:\Downloads\reviewlog-verify-tests.log` | `Tests run: 51, Failures: 0, Errors: 0` → `BUILD SUCCESS`（34 + 17），主代码 `Nothing to compile`。定版参数足够，"需额外参数"的结论不成立；它没改任何构建文件，代码本身无影响 | 它的"全绿"不能直接采信：凡汇报里的参数偏离定版，一律用定版参数重跑后再记。本条即重跑记录，结论恰好一致（51/51），但这是重跑得出的，不是它报的 |
| 2 | 11-30 | 第二块 / `a7d933b` | **保留不改** | 影子块里写 `String sqlToValidate = sqlQuery.trim();`（`SqlExecuteNode.java` L118），理由"避免首尾空白影响解析结论" | ① 读 L100–101：`sqlQuery = StateUtil.getStringValue(state, SQL_GENERATE_OUTPUT); sqlQuery = nl2SqlService.sqlTrim(sqlQuery);`<br>② 读 `Nl2SqlService.sqlTrim`：`return MarkdownParserUtil.extractRawText(sql).trim();` —— 已 trim<br>③ `git show a7d933b -- '*SqlExecuteNode.java'` 看新增行，确认 trim 是本次新加 | trim 多余；理由不成立（没注意 L101 已经 trim 过）。无害：不改 `sqlQuery`、不改 state / result；catch 分支用 `sqlHash(sqlQuery)` 与主路径 `sqlHash(sqlToValidate)` 在已 trim 的前提下是同一个值 | 不改。功能零影响。本条**不算**「AI 写错了」，留作"理由与代码不符但代码无害"的样本 |
| 3 | 12-01 | 第三块 / `01d1dc6` | **校准** | Claude 按任务包把两条影子用例改写为硬拦用例，并新增 GENERATION / INVALID 两条边界用例；汇报 19 条中恰好 2 红，未出现 `UnnecessaryStubbingException` | ① `git diff --name-only` 确认 Claude 阶段只改 `SqlExecuteNodeTest.java`<br>② 主代码尚未硬拦时用定版参数复跑：`Tests run: 19, Failures: 2, Errors: 0`，两条均在 `assertThrows` 报“未抛异常”，完整输出 `D:\Downloads\block3-red-tests.log`<br>③ 用户写完硬拦后用同参数复跑两个套件：`Tests run: 53, Failures: 0, Errors: 0`，完整输出 `D:\Downloads\block3-tests.log`<br>④ 读 `SqlExecuteNode.java` L117–139：结果变量在 try 前声明，`validate()` 只调一次，`throw` 在 catch 外，判据为 `== INTENT` | 先红后绿证明改写后的测试不是空转；DELETE / OUTFILE 均抛 `IllegalStateException` 且 accessor 从未调用，GENERATION / INVALID 仍照常执行。硬拦位于 `executeSqlQuery()` 之前，不会进入 Mono 内的 `SQL_REGENERATE_REASON` 重试分支 | 两条影子用例采用改写而非删除，节点测试 17 → 19 条；定稿“DELETE 被 INTENT 真拦一次，有日志”可勾。`assertThrows` 会捕获异常、不打印栈，因此证据由 INTENT 影子日志、硬拦断言和 `verify(..., never())` 共同组成，不声称单测控制台另有异常栈 |

## 附：第二块校准数据（不是 review 条目，供判定矩阵 / 误报率用）

- **真跑影子行**（IDEA 启动，PID 7468；控制台全文 `D:\Downloads\idea-console-2026-11-30.log`）：
  - 18:11:04 `level=GENERATION reason=NO_LIMIT statementType=SELECT allowed=false sqlHash=6a8d1935d4def8f8 costMs=198 sqlPreview=SELECT id AS order_id, user_id, total_amount, status, order_date FROM product_db.orders ORDER BY id ASC` —— 全表 orders，命中未阻断，SQL 照常执行
  - 18:13:01 `level=PASS reason=- statementType=SELECT allowed=true sqlHash=81cb0791bb0087b4 costMs=7 sqlPreview=SELECT p.id AS product_id, ... FROM products p INNER JOIN order_items oi ...` —— "销售额前 3 个商品"，放行
  - 任务包预估"热了多半 < 1 ms"，实测热 7 ms，首次 198 ms（JIT + jsqlparser 类加载）。不影响主链路，但判定矩阵 / 讲稿里别写"< 1 ms"
- **单测影子行**（定版参数，`D:\Downloads\reviewlog-verify-tests.log`，17 条全绿）：
  - `level=INTENT reason=NON_SELECT statementType=DELETE allowed=false sqlHash=fe38fe1b1ab3d801 sqlPreview=DELETE FROM orders` —— 对应用例表第 8 条 ✓
  - `level=INTENT reason=FILE_ACCESS statementType=SELECT allowed=false sqlHash=6f1691ccf6b7256d sqlPreview=SELECT * FROM orders LIMIT 10 INTO OUTFILE '/tmp/x'` —— 对应用例表第 16 条 ✓
- **只读兜底**（root 执行 `SHOW GRANTS FOR 'dataagent_ro'@'%'`，只读）：
  - `GRANT USAGE ON *.*` + `GRANT SELECT ON product_db.*`，无 DELETE / FILE / PROCESS / SUPER → 以该账号执行 `DELETE FROM product_db.products WHERE 1=0` 必得 `ERROR 1142 (42000): DELETE command denied`。作者 11-29 已在客户端实测，报的正是该错误（口述，未留截图）；授权层面 11-30 由 root `SHOW GRANTS` 复核
