package com.harness.model.conversation;

import com.harness.context.TokenEstimator;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class Conversation {
    private final String systemPrompt;
    private final List<Message> messages;

    private int countedTokens;
    private int countedMessages;

    public Conversation(String systemPrompt) {
        this.systemPrompt = systemPrompt;
        this.messages = new ArrayList<>();
        this.countedTokens = TokenEstimator.estimate(systemPrompt);
    }

    public void addUserMessage(String userMessage) {
        if (StringUtils.hasText(userMessage)) {
            this.messages.add(new UserMessage(userMessage));
        }
    }

    public void addAssistantMessage(@Nullable AssistantMessage assistantMessage) {
        if (assistantMessage != null) {
            this.messages.add(assistantMessage);
        }
    }

    public List<Message> toPromptMessages() {
        List<Message> messages = new ArrayList<>(this.messages.size() + 1);
        messages.add(new SystemMessage(this.systemPrompt));
        messages.addAll(this.messages);
        return messages;
    }

    public void addToolResponses(@Nullable ToolResponseMessage toolResponseMessage) {
        if (toolResponseMessage != null) {
            this.messages.add(toolResponseMessage);
        }
    }

    public void addSystemReminder(String systemReminder) {
        if (StringUtils.hasText(systemReminder)) {
            this.messages.add(new UserMessage("<system-reminder>\n%s\n</system-reminder>".formatted(systemReminder)));
        }
    }

    public void countedByModel(Usage usage) {
        Integer total = usage.getTotalTokens();
        if (total == null || total == 0) return; // счёта нет — остаёмся на оценке
        countedTokens = total;
        countedMessages = messages.size();
    }

    public int tokens() {
        return countedTokens + messages.subList(countedMessages, messages.size()).stream()
                .mapToInt(TokenEstimator::estimate)
                .sum();
    }

    public void replaceWithSummary(String summary) {
        countedTokens -= messages.subList(0, countedMessages).stream().mapToInt(TokenEstimator::estimate).sum();
        countedMessages = 0;
        this.messages.clear();
        this.messages.add(new UserMessage(summary));
    }

    public int clearToolResult(Set<String> toolNames, int keepRecent, String replacement) {
        int freed = 0;
        int seen = 0;

        for (int i = messages.size() - 1; i >=0; i --) {
            Message msg = messages.get(i);
            if (!(msg instanceof ToolResponseMessage tools)) {
                continue;
            }
            List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>(tools.getResponses());
            for (int j = responses.size() - 1; j >= 0; j --) {
                ToolResponseMessage.ToolResponse response = responses.get(j);
                if (!toolNames.contains(response.name()) || ++seen <= keepRecent) {
                    continue;
                }
                int saved = TokenEstimator.estimate(response.responseData()) - TokenEstimator.estimate(replacement);
                if (saved <= 0) {
                    continue;
                }
                freed += saved;
                if (i < countedMessages) {
                    countedTokens -= saved;
                }
                responses.set(j, new ToolResponseMessage.ToolResponse(response.id(), response.name(), replacement));

            }
            messages.set(i, ToolResponseMessage.builder().responses(responses).build());
        }
        return freed;
    }

    public void clear() {
        this.messages.clear();
        this.countedMessages = 0;
        this.countedTokens = 0;
    }

    public boolean isEmpty() {
        return false;
    }
}
