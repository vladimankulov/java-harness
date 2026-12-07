package com.harness.cli;

import org.springframework.stereotype.Component;

@Component
class ExitCommand implements SlashCommand {

    @Override
    public String name() {
        return "exit";
    }

    @Override
    public String description() {
        return "закончить сессию";
    }

    @Override
    public CommandResult call(String args) {
        return new CommandResult.Exit("Связь завершена.");
    }

}
