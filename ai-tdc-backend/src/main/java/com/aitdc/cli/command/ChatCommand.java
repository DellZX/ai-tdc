package com.aitdc.cli.command;

import java.util.Scanner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * 与 AI 助手进行交互式对话。
 *
 * <p>支持单次模式（{@code --message}）与交互式 REPL 模式。
 * 交互模式下输入 {@code exit}/{@code quit}/{@code q} 退出。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Command(
    name = "chat",
    description = "Interactive chat with AI assistant",
    mixinStandardHelpOptions = true
)
@Component
public class ChatCommand implements Runnable {

    // REPL 中 catch 异常时使用 SLF4J 输出，保留堆栈
    private static final Logger log = LoggerFactory.getLogger(ChatCommand.class);

    private final ChatClient chatClient;

    public ChatCommand(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    @Option(names = {"-m", "--message"},
        description = "One-shot message; if omitted, enters interactive REPL mode")
    private String message;

    @Override
    public void run() {
        if (message != null && !message.isBlank()) {
            System.out.println(ask(message));
            return;
        }
        runRepl();
    }

    /**
     * 交互式 REPL：逐行读取标准输入并调用 ChatClient，输出应答。
     */
    private void runRepl() {
        System.out.println("AI-TDC 交互式助手，输入 exit/quit/q 退出。");
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.print("ai-tdc> ");
            System.out.flush();
            if (!scanner.hasNextLine()) {
                break;
            }
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) {
                continue;
            }
            if (isExitCommand(input)) {
                break;
            }
            try {
                String response = ask(input);
                if (response != null) {
                    System.out.println(response);
                }
            } catch (Exception e) {
                // 调用失败：保留原 message 语义并附带完整堆栈
                log.error("调用失败：{}", e.getMessage(), e);
            }
        }
    }

    private String ask(String input) {
        return chatClient.prompt().user(input).call().content();
    }

    private static boolean isExitCommand(String input) {
        return "exit".equalsIgnoreCase(input)
            || "quit".equalsIgnoreCase(input)
            || "q".equalsIgnoreCase(input);
    }
}
