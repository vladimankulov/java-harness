package com.harness.cli;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Component
public class CommandRegistry {

    private final Map<String, SlashCommand> byName = new TreeMap<>();


    public CommandRegistry(List<SlashCommand> commands) {
        for (SlashCommand command : commands) {
            SlashCommand clash = byName.put(command.name(), command);
            if(clash != null){
                throw new IllegalStateException("две команды с именем '%s': %s и %s"
                        .formatted(command.name(), clash.getClass(), command.getClass()));
            }
        }
    }

    public List<SlashCommand> commands() {
        return List.copyOf(byName.values());
    }

    public CommandResult execute(String name, String args) {
        SlashCommand slashCommand = byName.get(name);
        if(slashCommand==null){
            return new CommandResult.Text("Нет команды /%s.".formatted(name));
        }
       return slashCommand.call(args);
    }
}
