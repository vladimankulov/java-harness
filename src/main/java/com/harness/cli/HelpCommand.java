package com.harness.cli;

import com.harness.cli.CommandResult.Text;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.stream.Collectors;

@Component
public class HelpCommand implements SlashCommand {
    private ObjectProvider<CommandRegistry> commandRegistryProvider;

    public HelpCommand(ObjectProvider<CommandRegistry> commandRegistryProvider) {
        this.commandRegistryProvider = commandRegistryProvider;
    }



    @Override
    public String name() {
        return "help";
    }

    @Override
    public String description() {
        return "показать список команд";
    }

    @Override
    public CommandResult call(String args) {
        String list = commandRegistryProvider.getObject().commands()
                .stream()
                .map(command -> "  /%-9s %s".formatted(command.name(), command.description()))
                .collect(Collectors.joining("\n"));

        return new Text("""
                Команды:
                %s
                Всё остальное уходит модели как вопрос.""".formatted(list));


    }
}
