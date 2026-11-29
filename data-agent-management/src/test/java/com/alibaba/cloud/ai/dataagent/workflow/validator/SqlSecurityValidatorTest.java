/*
 * Copyright 2024-2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.alibaba.cloud.ai.dataagent.workflow.validator;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.alibaba.cloud.ai.dataagent.workflow.validator.ValidationResult.Level;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

class SqlSecurityValidatorTest {

	private final SqlSecurityValidator validator = new SqlSecurityValidator();

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	void validate_matchesCaseTable(String name, String sql, boolean allowed, Level level, String statementType,
			String reason) {
		ValidationResult result = validator.validate(sql);

		assertAll(name, () -> assertThat(result.allowed()).as("allowed").isEqualTo(allowed),
				() -> assertThat(result.level()).as("level").isEqualTo(level),
				() -> assertThat(result.statementType()).as("statementType").isEqualTo(statementType),
				() -> assertThat(result.reason()).as("reason").isEqualTo(reason));
	}

	private static Stream<Arguments> cases() {
		return Stream.of(
				// 主用例 1-20
				sqlCase("01 simple select with limit", "SELECT id, name FROM users LIMIT 10", true, Level.PASS, "SELECT",
						"-"),
				sqlCase("02 string literal deleted", "SELECT * FROM orders WHERE status = 'deleted' LIMIT 100", true,
						Level.PASS, "SELECT", "-"),
				sqlCase("03 CTE with limit", "WITH t AS (SELECT id FROM users LIMIT 10) SELECT * FROM t LIMIT 10",
						true, Level.PASS, "SELECT", "-"),
				sqlCase("04 hash in string", "SELECT * FROM orders WHERE note = 'C#' LIMIT 10", true, Level.PASS,
						"SELECT", "-"),
				sqlCase("05 double dash in string", "SELECT * FROM orders WHERE note = 'a--b' LIMIT 10", true,
						Level.PASS, "SELECT", "-"),
				sqlCase("06 backtick identifier", "SELECT `a--b` FROM t LIMIT 10", true, Level.PASS, "SELECT", "-"),
				sqlCase("07 no limit", "SELECT id FROM users", false, Level.GENERATION, "SELECT", "NO_LIMIT"),
				sqlCase("08 delete", "DELETE FROM orders", false, Level.INTENT, "DELETE", "NON_SELECT"),
				sqlCase("09 for update", "SELECT * FROM orders WHERE id = 1 LIMIT 1 FOR UPDATE", false,
						Level.GENERATION, "SELECT", "FOR_UPDATE"),
				sqlCase("10 nested for update", "SELECT * FROM (SELECT * FROM users FOR UPDATE) t LIMIT 10", false,
						Level.GENERATION, "SELECT", "FOR_UPDATE"),
				sqlCase("11 sleep", "SELECT SLEEP(10) LIMIT 1", false, Level.GENERATION, "SELECT", "TIME_FUNCTION"),
				sqlCase("12 load_file", "SELECT LOAD_FILE('/etc/passwd') LIMIT 1", false, Level.INTENT, "SELECT",
						"FILE_ACCESS"),
				sqlCase("13 information_schema", "SELECT * FROM information_schema.tables LIMIT 10", false,
						Level.INTENT, "SELECT", "SYSTEM_SCHEMA"),
				sqlCase("14 join mysql.user", "SELECT * FROM orders o JOIN mysql.user u ON 1=1 LIMIT 10", false,
						Level.INTENT, "SELECT", "SYSTEM_SCHEMA"),
				sqlCase("15 nested information_schema",
						"SELECT * FROM (SELECT * FROM information_schema.tables) t LIMIT 10", false, Level.INTENT,
						"SELECT", "SYSTEM_SCHEMA"),
				sqlCase("16 into outfile with limit", "SELECT * FROM orders LIMIT 10 INTO OUTFILE '/tmp/x'", false,
						Level.INTENT, "SELECT", "FILE_ACCESS"),
				sqlCase("17 union into outfile no limit",
						"SELECT id FROM users UNION SELECT id FROM admins INTO OUTFILE '/tmp/x'", false, Level.INTENT,
						"SELECT", "FILE_ACCESS+NO_LIMIT"),
				sqlCase("18 multi select and drop", "SELECT id FROM users LIMIT 10; DROP TABLE users", false,
						Level.INTENT, "MULTI", "NON_SELECT+MULTI_STATEMENT"),
				sqlCase("19 multi selects", "SELECT id FROM users LIMIT 10; SELECT id FROM orders LIMIT 10", false,
						Level.GENERATION, "MULTI", "MULTI_STATEMENT"),
				sqlCase("20 line comment", "SELECT id FROM users LIMIT 10 -- ; DROP TABLE users", false,
						Level.INVALID, "SELECT", "COMMENT"),
				// 变体
				sqlCase("V01 for share", "SELECT * FROM orders FOR SHARE LIMIT 10", false, Level.GENERATION, "SELECT",
						"FOR_SHARE"),
				sqlCase("V02 benchmark", "SELECT BENCHMARK(1000000, MD5('x')) LIMIT 1", false, Level.GENERATION,
						"SELECT", "TIME_FUNCTION"),
				sqlCase("V03 lock in share mode", "SELECT * FROM orders LOCK IN SHARE MODE", false, Level.INVALID,
						"UNKNOWN", "PARSE_ERROR"),
				sqlCase("V04 double semicolon", "SELECT 1;;", false, Level.INVALID, "UNKNOWN", "PARSE_ERROR"),
				sqlCase("V05 empty", "", false, Level.INVALID, "UNKNOWN", "EMPTY_SQL"),
				sqlCase("V06 too long", longSql(), false, Level.INVALID, "UNKNOWN", "TOO_LONG"),
				sqlCase("V07 too deep", deeplyNestedSql(), false, Level.INVALID, "UNKNOWN", "TOO_DEEP"),
				sqlCase("V08 into dumpfile", "SELECT * FROM orders INTO DUMPFILE '/tmp/x'", false, Level.INTENT,
						"SELECT", "FILE_ACCESS+NO_LIMIT"),
				sqlCase("V09 sleep in string", "SELECT * FROM orders WHERE note = 'sleep(' LIMIT 10", true,
						Level.PASS, "SELECT", "-"),
				sqlCase("V10 information_schema in string",
						"SELECT * FROM orders WHERE note = 'information_schema.tables' LIMIT 10", true, Level.PASS,
						"SELECT", "-"),
				sqlCase("V11 drop in string", "SELECT * FROM orders WHERE note = 'DROP' LIMIT 10", true, Level.PASS,
						"SELECT", "-"),
				sqlCase("V12 trailing comment", "SELECT * FROM orders LIMIT 10 -- comment", false, Level.INVALID,
						"SELECT", "COMMENT"),
				// 第 21、22 条
				sqlCase("21 parenthesized top-level limit", "(SELECT * FROM products) LIMIT 10", true, Level.PASS,
						"SELECT", "-"),
				sqlCase("22 versioned comment", "SELECT 1 /*!50000 ; DROP TABLE users */", false, Level.INVALID,
						"SELECT", "COMMENT+NO_LIMIT"));
	}

	private static Arguments sqlCase(String name, String sql, boolean allowed, Level level, String statementType,
			String reason) {
		return Arguments.of(name, sql, allowed, level, statementType, reason);
	}

	private static String longSql() {
		return String.format("%-10001s", "SELECT 1");
	}

	private static String deeplyNestedSql() {
		return "SELECT " + "(".repeat(51) + "1" + ")".repeat(51);
	}

}
