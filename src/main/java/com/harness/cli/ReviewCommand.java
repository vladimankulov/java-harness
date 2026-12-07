package com.harness.cli;

import com.harness.cli.CommandResult.Prompt;
import org.springframework.stereotype.Component;

/**
 * {@code /review} — заготовленный вопрос. Разворачивается в текст и уходит модели, как команды
 * вида {@code prompt} в Claude Code: {@link Repl} отдаёт {@link Prompt} агенту, как обычный вопрос.
 */
@Component
class ReviewCommand implements SlashCommand {

    @Override
    public String name() {
        return "review";
    }

    @Override
    public String description() {
        return "разобрать незакоммиченные изменения или указанный файл";
    }

    @Override
    public CommandResult call(String args) {
        String scope = args.isEmpty() ? "незакоммиченные изменения" : args;
        return new Prompt("""
                Разбери %s. Посмотри, что изменилось, и скажи по существу:
                что здесь может сломаться, чего не хватает, что стоит упростить.
                Отвечай списком, каждый пункт — с путём к файлу. Ничего не правь.""".formatted(scope));
    }
}
