package com.harness.cli;

public sealed interface CommandResult {

    /** Показать человеку. Модель об этом не узнает. */
    record Text(String text) implements CommandResult { }

    /** Отдать модели как вопрос человека. */
    record Prompt(String prompt) implements CommandResult { }

    /** Закончить разговор. */
    record Exit(String farewell) implements CommandResult { }
}
