package com.harness.context.compact;

import com.harness.agent.event.AgentEvent;
import com.harness.model.conversation.Conversation;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Component
public class Compactor {
    public static final int KEEP_RECENT_RESULTS = 5;
    public static final String TOOL_CLEAR_REPLACEMENT = "<Old tool result content cleared>";

    private static final int AUTO_COMPACT_PERCENTAGE = 40;
    public static final String AUTO_COMPACT_REQUEST = """
            Summarize the conversation above. This summary will REPLACE the conversation:
            everything you leave out is lost. Respond with plain text only, do not use tools.
            
            Cover, in this order:
            1. The user's request and intent in their own words where possible.
            2. What you have already done, and what came out of it.
            3. Files you read or changed with paths.
            4. Errors you hit and how you resolved them.
            5. Facts you established that are expensive to establish again.
            6. All user messages, one by one, each copied as is in full, word for word.
            Never shorten one with "..." or a "[placeholder]". The numbers, names, paths the user gave you exists nowhere.
            7. What remains unfished.
            8. The exact next step.
            """;

    public static final String AUTO_COMPACT_EXPLANATION_HEADER = """
            This conversation is being continued from a previous conversation that ran out of context.
            This summary below covers the earlier portion of the conversation.
            
            """;

    private final Set<String> toolForClearing = Set.of("Bash", "Read", "Edit", "Write", "Glob", "Grep");

    private final ChatModel chatModel;
    private final int compactThreshold;
    private final ApplicationEventPublisher publisher;

    public Compactor(ChatModel chatModel,
                     ApplicationEventPublisher publisher,
                     @Value("${spring.ai.ollama.chat.num-ctx}") int contextWindow) {
        this.chatModel = chatModel;
        this.publisher = publisher;
        this.compactThreshold = contextWindow * AUTO_COMPACT_PERCENTAGE / 100;
    }

    public String autoCompact(Conversation conversation) {
        if (conversation.tokens() < this.compactThreshold) {
            return null;
        }
        return compact(conversation);
    }

    public String microCompact(Conversation conversation) {
        if (conversation.tokens() < this.compactThreshold) {
            return null;
        }
        int freed = conversation.clearToolResult(toolForClearing, KEEP_RECENT_RESULTS, TOOL_CLEAR_REPLACEMENT);
        if (freed > 0) {
            publisher.publishEvent(new AgentEvent.ContextChanged("microCompact"));
        }
        return null;
    }

    public String compact(Conversation conversation) {
        List<Message> messages = new ArrayList<>(conversation.toPromptMessages());
        messages.add(new UserMessage(AUTO_COMPACT_REQUEST));

        String summary = chatModel.call(new Prompt(messages)).getResult().getOutput().getText();
        conversation.replaceWithSummary(AUTO_COMPACT_EXPLANATION_HEADER + summary);
        publisher.publishEvent(new AgentEvent.ContextChanged("autoCompact"));
        return summary;
    }

}
