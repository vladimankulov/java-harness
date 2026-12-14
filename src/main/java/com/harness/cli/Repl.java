package com.harness.cli;

import com.harness.agent.Agent;
import com.harness.agent.RepeatedCallGuard;
import com.harness.cli.CommandResult.Exit;
import com.harness.cli.CommandResult.Prompt;
import com.harness.cli.CommandResult.Text;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;

import static com.harness.permission.PermissionDecision.ask;

@Component
@Profile("!test")
public class Repl implements CommandLineRunner {
    private final Agent agent;
    private final BufferedReader input;
    private final CommandRegistry commandRegistry;

    public Repl(Agent agent, BufferedReader consoleReader, CommandRegistry commandRegistry) {
        this.agent = agent;
        this.input = consoleReader;
        this.commandRegistry = commandRegistry;
    }

    @Override
    public void run(String... args) throws Exception {
        System.out.println("Введите вопрос.");
        String line;
        while ((line = readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            if (line.startsWith("/")) {
                switch (runCommand(line.strip())) {
                    case Text(String text) -> System.out.println(text);
                    case Prompt(String prompt) -> ask(prompt);
                    case Exit(String farewell) -> {
                        System.out.println(farewell);
                        return;
                    }
                }
                continue;
            }
            ask(line.strip());
        }
    }

    private CommandResult runCommand(String line) {
        String[] nameAndArgs = line.substring(1).split(" ", 2);
        String args = nameAndArgs.length > 1 ? nameAndArgs[1].strip() : "";
        return commandRegistry.execute(nameAndArgs[0], args);
    }


    private @Nullable String readLine() throws IOException {
        System.out.print("> ");
        System.out.flush();
        return input.readLine();
    }

    /** Ответ печатается кусочками, по мере генерации. Возвращённый целиком нужен тестам и субагенту. */
    private void ask(String question) {
        agent.run(question, this::show);
        System.out.println();
    }

    /** Кусок без перевода строки застрял бы в буфере — выталкиваем сразу. */
    private void show(String piece) {
        System.out.print(piece);
        System.out.flush();
    }


}

