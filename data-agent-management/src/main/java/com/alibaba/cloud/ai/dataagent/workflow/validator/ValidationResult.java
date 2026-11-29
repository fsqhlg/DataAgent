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

/**
 * Structured result returned by {@link SqlSecurityValidator}.
 *
 * @param allowed whether the SQL may execute without intervention
 * @param level the highest severity found while validating the SQL
 * @param statementType parsed statement type, {@code MULTI}, or {@code UNKNOWN}
 * @param reason stable reason codes joined by {@code +}, or {@code -} when the SQL
 * passes
 */
public record ValidationResult(boolean allowed, Level level, String statementType, String reason) {

	/**
	 * Severity order: {@code PASS < GENERATION < INVALID < INTENT}.
	 */
	public enum Level {

		PASS, GENERATION, INVALID, INTENT

	}

	public static ValidationResult of(Level level, String statementType, String reason) {
		return new ValidationResult(level == Level.PASS, level, statementType, reason);
	}

}
