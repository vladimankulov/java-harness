package com.harness.cli;

import com.harness.agent.Agent;
import com.harness.cli.CommandResult.Text;
import org.springframework.stereotype.Component;

/** {@code /clear} — новая задача, новая сессия: агент забывает разговор и план. */
@Component
class ClearCommand implements SlashCommand {

    private final Agent agent;

    ClearCommand(Agent agent) {
        this.agent = agent;
    }

    @Override
    public String name() {
        return "clear";
    }

    @Override
    public String description() {
        return "забыть разговор и начать заново";
    }

    @Override
    public CommandResult call(String args) {
        agent.clear();
        return new Text("История очищена.");
    }
}
