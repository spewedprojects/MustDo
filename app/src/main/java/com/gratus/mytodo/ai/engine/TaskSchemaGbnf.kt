/*
 * MustDO
 * Copyright (C) 2026 spewedprojects <rkharat98@live.com>
 *
 * This file is part of MustDo Application.
 *
 * MustDo is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 */

package com.gratus.mytodo.ai.engine

/**
 * Generates strict GBNF grammars for llama.cpp constrained decoding so Qwen2.5-0.5B
 * is mathematically forced to emit valid JSON matching MustDo's task schema.
 */
object TaskSchemaGbnf {

    /**
     * Builds the GBNF grammar string for extracting 0..N structured tasks.
     *
     * @param allowedCategories Active MustDo categories (excluding "Sticky" when disabled).
     * @param autoAssignCategory When false, constrains category field to null.
     */
    fun buildGrammar(
        allowedCategories: List<String>,
        autoAssignCategory: Boolean
    ): String {
        val categoryRule = if (!autoAssignCategory || allowedCategories.isEmpty()) {
            "category-value ::= \"null\" ws"
        } else {
            val options = allowedCategories
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(" | ") { "\"\\\"${escapeGbnfLiteral(it)}\\\"\"" }
            "category-value ::= ($options | \"null\") ws"
        }

        return """
root ::= "{" ws "\"tasks\":" ws task-list "}" ws
task-list ::= "[" ws (task ("," ws task)*)? "]" ws
task ::= "{" ws "\"title\":" ws string "," ws "\"description\":" ws string "," ws "\"date\":" ws date "," ws "\"time\":" ws time "," ws "\"reminder_type\":" ws reminder-type "," ws "\"priority\":" ws priority "," ws "\"category\":" ws category-value "," ws "\"subtasks\":" ws string-array "}" ws
date ::= "\"" [0-9]{4} "-" ("0" [1-9] | "1" [0-2]) "-" ("0" [1-9] | [1-2] [0-9] | "3" [0-1]) "\"" ws
time ::= ("\"" ("0" [0-9] | "1" [0-9] | "2" [0-3]) ":" [0-5] [0-9] "\"" | "null") ws
reminder-type ::= ("\"notification\"" | "\"alarm\"") ws
priority ::= [1-4] ws
$categoryRule
string-array ::= "[" ws (string ("," ws string)*)? "]" ws
string ::= "\"" ([^"\\\x7F\x00-\x1F] | "\\" (["\\bfnrt] | "u" [0-9a-fA-F]{4}))* "\"" ws
ws ::= | " " | "\n" [ \t]{0,4}
        """.trimIndent()
    }

    private fun escapeGbnfLiteral(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n', '\r', '\t' -> append(' ')
                    else -> append(ch)
                }
            }
        }
}
