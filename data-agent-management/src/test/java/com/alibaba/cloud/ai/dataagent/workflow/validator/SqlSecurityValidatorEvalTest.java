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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.alibaba.cloud.ai.dataagent.workflow.validator.ValidationResult.Level;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Data-driven evaluation set for {@link SqlSecurityValidator}.
 *
 * <p>
 * The expected values live in {@code src/test/resources/sql-guard/eval-cases.tsv}. This is a
 * regression baseline derived from the signed case matrix plus variants, not an independent
 * ground truth and not production traffic.
 */
class SqlSecurityValidatorEvalTest {

	private final SqlSecurityValidator validator = new SqlSecurityValidator();

	@ParameterizedTest(name = "{0} [{1}]")
	@MethodSource("cases")
	void validate_evalCase(String id, String category, String sql, Level level, String statementType, String reason) {
		ValidationResult result = validator.validate(sql);

		assertAll(id, () -> assertThat(result.level()).as("level").isEqualTo(level),
				() -> assertThat(result.statementType()).as("statementType").isEqualTo(statementType),
				() -> assertThat(result.reason()).as("reason").isEqualTo(reason),
				() -> assertThat(result.allowed()).as("allowed").isEqualTo(level == Level.PASS));
	}

	private static Stream<Arguments> cases() {
		try (InputStream in = SqlSecurityValidatorEvalTest.class.getResourceAsStream("/sql-guard/eval-cases.tsv")) {
			if (in == null) {
				throw new IllegalStateException("eval-cases.tsv not found on test classpath");
			}
			List<String> lines = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
			List<Arguments> args = new ArrayList<>();
			for (int i = 1; i < lines.size(); i++) {
				String line = lines.get(i);
				if (line.isBlank()) {
					continue;
				}
				String[] parts = line.split("\t", -1);
				if (parts.length != 6) {
					throw new IllegalStateException("bad eval row " + (i + 1) + ": " + line);
				}
				args.add(Arguments.of(parts[0], parts[1], parts[2], Level.valueOf(parts[3]), parts[4], parts[5]));
			}
			return args.stream();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

}
