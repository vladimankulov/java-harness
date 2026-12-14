package fixtures;

import org.jspecify.annotations.NonNull;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class ScriptedChatModel implements ChatModel {

    private final List<Prompt> receivedPrompts = new ArrayList<>();
    private final Deque<AssistantMessage> script = new ArrayDeque<>();

    public static ScriptedChatModel replyingWith(String... messages) {
        ScriptedChatModel scriptedChatModel = new ScriptedChatModel();
        for (String msg : messages) {
            scriptedChatModel.script.add(new AssistantMessage(msg));
        }
        return scriptedChatModel;
    }

    public ScriptedChatModel then(String msg) {
        this.script.add(new AssistantMessage(msg));
        return this;
    }

    public ScriptedChatModel then(AssistantMessage msg) {
        this.script.add(msg);
        return this;
    }

    @Override
    public ChatResponse call(@NonNull Prompt prompt) {
        this.receivedPrompts.add(prompt);
        AssistantMessage next = this.script.poll();
        if (next == null) {
            throw new IllegalStateException("Invalid scenario. Agent made more calls then expected: (%d)"
                    .formatted(this.receivedPrompts.size())
            );
        }
        return new ChatResponse(List.of(new Generation(next)));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        AssistantMessage next = call(prompt).getResult().getOutput();
        String text = next.getText() == null ? "" : next.getText();
        List<ChatResponse> chunks = new ArrayList<>();
        for (int i = 0; i < text.length(); i += 3) {
            String piece = text.substring(i, Math.min(i + 3, text.length()));
            chunks.add(new ChatResponse(List.of(new Generation(new AssistantMessage(piece)))));
        }
        AssistantMessage last = AssistantMessage.builder().content("").toolCalls(next.getToolCalls()).build();
        chunks.add(new ChatResponse(List.of(new Generation(last))));
        return Flux.fromIterable(chunks);
    }

    public List<Prompt> getReceivedPrompts() {
        return List.copyOf(this.receivedPrompts);
    }

    public Prompt lastPrompt() {
        return this.receivedPrompts.getLast();
    }

    public int callCount() {
        return this.receivedPrompts.size();
    }
}
