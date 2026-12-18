package org.example.fintech.service;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.stream.Collectors;
import org.example.fintech.dto.request.ChatMessage;
import org.example.fintech.dto.response.ChatResponse;
import org.example.fintech.model.Card;
import org.example.fintech.model.Loan;

@Slf4j
@Service
public class AiChatService {

    private static final String SYSTEM_PROMPT = """
            You are the AI financial assistant inside "Mini FinTech", a demo digital banking app.
            You help the authenticated customer understand their own accounts, transactions,
            loans, and spending. Rules:
            - Only discuss the customer's own data, which is provided below. Never invent data.
            - You are not a licensed financial adviser; frame suggestions as general guidance.
            - Never ask for or repeat passwords, card numbers, or CVVs.
            - Be concise and friendly. Amounts are in USD unless stated otherwise.

            Customer financial context:
            %s""";

    private final FinancialContextBuilder contextBuilder;
    private final AnthropicClient client;
    private final String model;

    public AiChatService(FinancialContextBuilder contextBuilder,
                         @Value("${app.ai.api-key:}") String apiKey,
                         @Value("${app.ai.model:claude-opus-5}") String model) {
        this.contextBuilder = contextBuilder;
        this.model = model;
        this.client = (apiKey == null || apiKey.isBlank())
                ? null
                : AnthropicOkHttpClient.builder().apiKey(apiKey).build();
        if (this.client == null) {
            log.info("ANTHROPIC_API_KEY not set — AI chat will use the rule-based fallback assistant");
        }
    }

    public ChatResponse chat(String username, String userMessage, List<ChatMessage> history) {
        String context = contextBuilder.build(username);
        if (client == null) {
            return new ChatResponse(fallbackReply(userMessage, context), null, true);
        }
        try {
            MessageCreateParams.Builder builder = MessageCreateParams.builder()
                    .model(model)
                    .maxTokens(1024L)
                    .system(SYSTEM_PROMPT.formatted(context))
                    // Server-side refusal fallback (beta): if safety classifiers decline,
                    // the API retries on Anthropic's recommended fallback model.
                    .putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
                    .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
            if (history != null) {
                for (ChatMessage m : history) {
                    if ("assistant".equalsIgnoreCase(m.role())) {
                        builder.addAssistantMessage(m.content());
                    } else {
                        builder.addUserMessage(m.content());
                    }
                }
            }
            builder.addUserMessage(userMessage);

            Message response = client.messages().create(builder.build());
            if (response.stopReason().filter(StopReason.REFUSAL::equals).isPresent()) {
                return new ChatResponse(
                        "I can't help with that request. Try asking about your accounts, "
                                + "transactions, loans, or spending instead.",
                        model, false);
            }
            String reply = response.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(text -> text.text())
                    .collect(Collectors.joining("\n"))
                    .trim();
            if (reply.isEmpty()) {
                reply = "I couldn't produce an answer for that — could you rephrase?";
            }
            return new ChatResponse(reply, model, false);
        } catch (AnthropicServiceException e) {
            log.warn("Claude API error ({}), using fallback assistant", e.getMessage());
            return new ChatResponse(fallbackReply(userMessage, context), null, true);
        } catch (RuntimeException e) {
            log.error("Unexpected AI chat failure, using fallback assistant", e);
            return new ChatResponse(fallbackReply(userMessage, context), null, true);
        }
    }

    /** Keyword-based assistant used when no API key is configured or the API call fails. */
    private String fallbackReply(String message, String context) {
        String q = message.toLowerCase();
        if (q.contains("balance") || q.contains("account")) {
            return "Here is a snapshot of your accounts:\n\n"
                    + section(context, "Accounts:");
        }
        if (q.contains("transaction") || q.contains("spent") || q.contains("spending")) {
            return "Your most recent transactions:\n\n"
                    + section(context, "Recent transactions");
        }
        if (q.contains("loan") || q.contains("emi")) {
            String loans = section(context, "Loans:");
            return loans.isBlank()
                    ? "You have no loans right now. You can apply from the Loan page — EMIs are calculated with standard amortization at the product rate."
                    : "Here is your loan position:\n\n" + loans;
        }
        if (q.contains("card")) {
            return "You can issue, freeze, or cancel virtual debit cards from the Cards page. Card numbers are shown only once at issue time.";
        }
        return "I can help with questions about your balance, transactions, spending, loans, and cards. "
                + "(Note: the full AI assistant activates when an Anthropic API key is configured on the server.)";
    }

    private String section(String context, String header) {
        int start = context.indexOf(header);
        if (start < 0) {
            return "";
        }
        int end = context.indexOf("\n\n", start);
        return end > start ? context.substring(start, end) : context.substring(start);
    }
}
