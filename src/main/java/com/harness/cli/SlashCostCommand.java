package com.harness.cli;

import com.harness.agent.Agent;
import com.harness.agent.Conversation;
import com.harness.context.Compactor;
import org.springframework.stereotype.Component;

/**
 * {@code /cost} — показывает стоимость текущего разговора.
 * Один токен стоит 0,01 скайбакса.
 */
@Component
class SlashCostCommand implements SlashCommand {

    private final Agent agent;

    SlashCostCommand(Agent agent) {
        this.agent = agent;
    }

    @Override
    public String name() {
        return "cost";
    }

    @Override
    public String description() {
        return "показать стоимость текущего разговора";
    }

    @Override
    public CommandResult call(String args) {
        Conversation conversation = agent.conversation();
        int tokens = conversation.tokens();
        double cost = tokens * 0.01;
        return new CommandResult.Text("Стоимость: " + String.format("%.2f", cost) + " скайбакса (" + tokens + " токенов)");
    }
}
