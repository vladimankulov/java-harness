package com.harness.cli;

import com.harness.agent.Agent;
import com.harness.cli.CommandResult.Text;
import com.harness.context.compact.Compactor;
import com.harness.model.conversation.Conversation;
import org.springframework.stereotype.Component;

/**
 * {@code /compact} — пересказать историю сейчас, не дожидаясь порога. Человек знает то, чего
 * не знает порог из урока 9: прошлая тема закрыта, её подробности больше не понадобятся.
 */
@Component
class CompactCommand implements SlashCommand {

    private final Agent agent;
    private final Compactor compactor;

    CompactCommand(Agent agent, Compactor compactor) {
        this.agent = agent;
        this.compactor = compactor;
    }

    @Override
    public String name() {
        return "compact";
    }

    @Override
    public String description() {
        return "сжать историю пересказом, не дожидаясь порога";
    }

    @Override
    public CommandResult call(String args) {
        Conversation conversation = agent.conversation();
        if (conversation.isEmpty()) {
            return new Text("Сжимать нечего — история пуста.");
        }
        int before = conversation.tokens();
        compactor.compact(conversation);
        return new Text("Сжато: %d → %d токенов.".formatted(before, conversation.tokens()));
    }
}
