package stsagent.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import stsagent.config.AgentConfig;
import stsagent.llm.LLMClient;
import stsagent.llm.LLMMessage;
import stsagent.mcp.MCPClient;
import stsagent.tools.BuiltinTools;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Unified Agent for Slay the Spire.
 * Combines state reading (builtin tools) with action execution (MCP).
 */
public class Agent {
    private static final Logger logger = LogManager.getLogger(Agent.class);
    private static final int MAX_ITERATIONS = 20;

    // Chat history management
    private static final int MAX_HISTORY_MESSAGES = 12;  // Trigger summarization threshold
    private static final int KEEP_RECENT_MESSAGES = 3;   // Keep recent message pairs after summarization
    private static final int MAX_HISTORY_CONTENT_CHARS = 700;
    private static final int MAX_HISTORY_SUMMARY_CHARS = 900;
    private static final int MAX_LONG_MEMORY_CHARS = 1400;
    private static final int MAX_TOOL_RESULT_CHARS = 900;

    private final LLMClient llmClient;
    private final MCPClient mcpClient;
    private final BuiltinTools builtinTools;
    private final AgentConfig config;
    private final ExperienceMemory experienceMemory;

    // Persistent chat history (thread-safe access via synchronized)
    private final List<LLMMessage> chatHistory = new ArrayList<>();
    private String historySummary = null;  // Summarized history
    private final Object historyLock = new Object();  // Lock for thread-safe access

    private volatile boolean running = false;
    private volatile boolean stopRequested = false;

    public Agent(LLMClient llmClient, MCPClient mcpClient, AgentConfig config) {
        this.llmClient = llmClient;
        this.mcpClient = mcpClient;
        this.builtinTools = new BuiltinTools();
        this.config = config;
        this.experienceMemory = new ExperienceMemory(config.getKnowledgeDir(), config.getMemorySummaryLimit());
    }

    public boolean isRunning() {
        return running;
    }

    public void stop() {
        stopRequested = true;
    }

    public AgentConfig getConfig() {
        return config;
    }

    public void updateLlmConfig(String baseUrl, String apiKey, String model) {
        if (baseUrl != null && !baseUrl.trim().isEmpty()) {
            String normalizedBaseUrl = LLMClient.normalizeBaseUrl(baseUrl);
            config.setLlmBaseUrl(normalizedBaseUrl);
            llmClient.setBaseUrl(normalizedBaseUrl);
        }
        if (apiKey != null) {
            config.setLlmApiKey(apiKey.trim());
            llmClient.setApiKey(apiKey.trim());
        }
        if (model != null && !model.trim().isEmpty()) {
            config.setLlmModel(model.trim());
            llmClient.setModel(model.trim());
        }
        config.saveConfig();
    }

    public CompletableFuture<List<String>> fetchAvailableModels(String baseUrl, String apiKey) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String resolvedBaseUrl = (baseUrl != null && !baseUrl.trim().isEmpty())
                        ? LLMClient.normalizeBaseUrl(baseUrl)
                        : config.getLlmBaseUrl();
                String resolvedApiKey = apiKey != null ? apiKey.trim() : config.getLlmApiKey();
                LLMClient tempClient = new LLMClient(
                        resolvedApiKey,
                        resolvedBaseUrl,
                        config.getLlmModel()
                );
                return tempClient.listModels();
            } catch (Exception e) {
                logger.warn("Failed to fetch models", e);
                throw new RuntimeException("获取模型列表失败: " + formatError(e), e);
            }
        });
    }

    /**
     * Analyze current game state (read-only, no actions).
     */
    public void analyze(Consumer<String> onOutput, Runnable onComplete) {
        // Atomically check and set running flag to prevent race condition
        synchronized (this) {
            if (!checkReady(onOutput, onComplete)) return;
            running = true;
            stopRequested = false;
        }

        CompletableFuture.runAsync(() -> {
            try {
                runLoop(Mode.ANALYZE, null, onOutput);
            } catch (Exception e) {
                logger.error("Analyze error", e);
                onOutput.accept("\n[分析错误] " + formatError(e));
            } finally {
                running = false;
                onComplete.run();
            }
        });
    }

    /**
     * Play the game autonomously (REACT loop with actions).
     * Now with continuous play - keeps playing across floors and game sessions.
     */
    public void play(Consumer<String> onOutput, Runnable onComplete) {
        // Atomically check and set running flag to prevent race condition
        synchronized (this) {
            if (!checkReady(onOutput, onComplete)) return;

            // Check MCP availability for play mode
            if (!mcpClient.isAvailable()) {
                onOutput.accept("MCP server not available. Start MCPTheSpire first!");
                onComplete.run();
                return;
            }

            running = true;
            stopRequested = false;
        }

        CompletableFuture.runAsync(() -> {
            try {
                continuousPlayLoop(onOutput);
            } catch (Exception e) {
                logger.error("Play error", e);
                onOutput.accept("\n[自动爬塔错误] " + formatError(e));
                stopRequested = true;
            } finally {
                running = false;
                onComplete.run();
            }
        });
    }

    /**
     * Continuous play loop - keeps playing across floors and game sessions.
     * Only stops when user presses Stop or game ends and can't continue.
     */
    private void continuousPlayLoop(Consumer<String> onOutput) {
        int totalFloors = 0;
        int runCount = 0;
        String lastScreenType = "";
        boolean wasInCombat = false;
        String lastDecision = "";

        while (!stopRequested) {
            // Check if MCP is still available
            if (!mcpClient.isAvailable()) {
                onOutput.accept("\n[MCP服务器断开连接，停止游戏。]");
                break;
            }

            // Run one REACT loop
            String result = runLoop(Mode.PLAY, null, onOutput);
            if (result != null && !result.trim().isEmpty()) {
                lastDecision = result;
            }

            if (stopRequested) break;

            // Analyze what happened and decide next action
            try {
                Thread.sleep(500); // Brief pause to let game state settle
            } catch (InterruptedException e) {
                break;
            }

            // Check game state
            String gameState = builtinTools.execute(BuiltinTools.GET_GAME_STATE, null);
            String screenState = builtinTools.execute(BuiltinTools.GET_SCREEN, null);
            boolean isGameOver = builtinTools.getReader().isGameOver();
            boolean isMainMenu = builtinTools.getReader().isMainMenu();
            boolean inGame = builtinTools.getReader().isInGame();
            boolean inCombat = builtinTools.getReader().isInCombat();
            String currentScreen = builtinTools.getReader().getScreenType();

            logger.info("Post-loop state: gameOver={}, mainMenu={}, inGame={}", isGameOver, isMainMenu, inGame);

            if (isGameOver) {
                // Game ended (death or victory)
                runCount++;
                onOutput.accept("\n[游戏结束！第" + runCount + "局完成。]");

                // Save knowledge
                recordExperience("run_end", runCount, totalFloors, currentScreen, lastDecision);
                saveKnowledge(runCount, totalFloors, onOutput);

                // Reset for new game
                totalFloors = 0;
                wasInCombat = false;

                // Try to start a new game after a brief pause
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    break;
                }

                // Start new game
                onOutput.accept("\n[开始新一局游戏...]");
                startNewGame(onOutput);

            } else if (isMainMenu) {
                // At main menu - start new game
                onOutput.accept("\n[在主菜单，开始新游戏...]");
                startNewGame(onOutput);

            } else if (inGame) {
                if (wasInCombat && !inCombat) {
                    recordExperience("combat_end", runCount, totalFloors, currentScreen, lastDecision);
                }
                wasInCombat = inCombat;

                // Still in game - check if we're on a new floor
                try {
                    int currentFloor = com.megacrit.cardcrawl.dungeons.AbstractDungeon.floorNum;
                    if (currentFloor > totalFloors) {
                        totalFloors = currentFloor;
                        onOutput.accept("\n[到达第 " + totalFloors + " 层]");
                        recordExperience("floor_reached", runCount, totalFloors, currentScreen, lastDecision);
                    }
                } catch (Exception e) {
                    logger.debug("Could not read floor number", e);
                }

                // Check screen type to see if we need to handle something
                if (currentScreen.equals(lastScreenType)) {
                    // Screen didn't change after REACT loop - might be stuck
                    // Try to auto-handle common stuck scenarios
                    handleStuckScenario(currentScreen, onOutput);
                }
                lastScreenType = currentScreen;

            } else {
                // Unknown state - wait and try again
                logger.info("Unknown game state, waiting...");
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }

        onOutput.accept("\n[持续游戏已停止。本次游玩层数: " + totalFloors + "]");
    }

    /**
     * Start a new game with a random character.
     */
    private void startNewGame(Consumer<String> onOutput) {
        try {
            // Build start_game action
            JsonArray actions = new JsonArray();
            JsonObject startAction = new JsonObject();
            startAction.addProperty("action", "start_game");
            startAction.addProperty("character", config.getAutoCharacter());
            startAction.addProperty("ascension", config.getAutoAscension());
            actions.add(startAction);

            MCPClient.ToolResult result = mcpClient.executeActions(actions);
            if (result.success) {
                onOutput.accept("\n[新游戏已开始，角色：" + config.getAutoCharacter() + " A" + config.getAutoAscension() + "]");
            } else {
                onOutput.accept("\n[启动新游戏失败: " + result.message + "]");
                // Wait longer before retry
                try { Thread.sleep(5000); } catch (InterruptedException ignored) {}
            }
        } catch (Exception e) {
            logger.error("Error starting new game", e);
            onOutput.accept("\n[启动新游戏出错: " + e.getMessage() + "]");
        }
    }

    /**
     * Handle scenarios where the agent might be stuck.
     */
    private void handleStuckScenario(String screenType, Consumer<String> onOutput) {
        try {
            // Common stuck scenarios and their fixes
            if (screenType.equals("MAP")) {
                // On map screen - try to click a node
                logger.info("Attempting to select map node...");
                JsonArray actions = new JsonArray();
                JsonObject chooseAction = new JsonObject();
                chooseAction.addProperty("action", "choose");
                chooseAction.addProperty("choice_index", 1); // Pick first available node
                actions.add(chooseAction);
                mcpClient.executeActions(actions);
            } else if (screenType.equals("COMBAT_REWARD")) {
                // Collect rewards and proceed
                logger.info("Attempting to collect combat rewards...");
                JsonArray actions = new JsonArray();
                for (int i = 0; i < 5; i++) {
                    JsonObject chooseAction = new JsonObject();
                    chooseAction.addProperty("action", "choose");
                    chooseAction.addProperty("choice_index", i + 1);
                    actions.add(chooseAction);
                }
                JsonObject proceedAction = new JsonObject();
                proceedAction.addProperty("action", "proceed");
                actions.add(proceedAction);
                mcpClient.executeActions(actions);
            } else if (screenType.equals("CARD_REWARD")) {
                // Pick first card or skip
                logger.info("Attempting to handle card reward...");
                JsonArray actions = new JsonArray();
                JsonObject chooseAction = new JsonObject();
                chooseAction.addProperty("action", "choose");
                chooseAction.addProperty("choice_index", 1);
                actions.add(chooseAction);
                mcpClient.executeActions(actions);
            } else if (screenType.equals("GAME_OVER")) {
                // Game over - proceed to return to menu
                logger.info("Attempting to proceed from game over...");
                JsonArray actions = new JsonArray();
                JsonObject proceedAction = new JsonObject();
                proceedAction.addProperty("action", "proceed");
                actions.add(proceedAction);
                mcpClient.executeActions(actions);
            }
        } catch (Exception e) {
            logger.debug("Error handling stuck scenario", e);
        }
    }

    /**
     * Save game knowledge to files.
     */
    private void saveKnowledge(int runCount, int totalFloors, Consumer<String> onOutput) {
        try {
            String gameState = safeBuiltin(BuiltinTools.GET_GAME_STATE);
            String deck = safeBuiltin(BuiltinTools.GET_DECK);
            String relics = safeBuiltin(BuiltinTools.GET_RELICS);
            String summary;
            synchronized (historyLock) {
                summary = historySummary;
            }
            Path filePath = experienceMemory.saveRunReport(runCount, totalFloors, summary, gameState, deck, relics);

            onOutput.accept("\n[知识已保存: " + filePath.getFileName() + "]");
            logger.info("Knowledge saved to {}", filePath);

        } catch (IOException e) {
            logger.error("Failed to save knowledge", e);
            onOutput.accept("\n[知识保存失败: " + e.getMessage() + "]");
        }
    }

    /**
     * Get screen type from game state (helper).
     */
    private String getScreenTypeFromState() {
        try {
            return builtinTools.getReader().getScreenType();
        } catch (Exception e) {
            return "UNKNOWN";
        }
    }

    /**
     * Answer a question about the game.
     */
    public void chat(String question, Consumer<String> onOutput, Runnable onComplete) {
        // Atomically check and set running flag to prevent race condition
        synchronized (this) {
            if (!checkReady(onOutput, onComplete)) return;
            running = true;
            stopRequested = false;
        }

        CompletableFuture.runAsync(() -> {
            try {
                runLoop(Mode.CHAT, question, onOutput);
            } catch (Exception e) {
                logger.error("Chat error", e);
                onOutput.accept("\n[聊天错误] " + formatError(e));
            } finally {
                running = false;
                onComplete.run();
            }
        });
    }

    private boolean checkReady(Consumer<String> onOutput, Runnable onComplete) {
        if (running) {
            onOutput.accept("Agent is already running...");
            onComplete.run();
            return false;
        }
        if (!config.hasApiKey()) {
            onOutput.accept("API key not configured. Edit config file.");
            onComplete.run();
            return false;
        }
        return true;
    }

    private enum Mode {
        ANALYZE,  // Read-only analysis
        PLAY,     // Full REACT loop with actions
        CHAT      // Answer questions
    }

    private String runLoop(Mode mode, String userInput, Consumer<String> onOutput) {
        // Build tool list
        JsonArray tools = buildToolList(mode);

        // Build messages based on mode (all modes include history for context)
        List<LLMMessage> messages = new ArrayList<>();
        messages.add(LLMMessage.system(buildSystemPrompt(mode)));

        // Inject history context for all modes
        synchronized (historyLock) {
            if (historySummary != null) {
                messages.add(LLMMessage.system("之前的对话摘要：\n" + compactForPrompt(historySummary, MAX_HISTORY_SUMMARY_CHARS)));
            }
            // Add recent chat history so LLM knows what was discussed
            if (!chatHistory.isEmpty()) {
                messages.addAll(compactHistoryForPrompt(chatHistory));
            }
        }

        // Add user prompt based on mode
        messages.add(LLMMessage.user(buildUserPrompt(mode, userInput)));

        String lastAssistantContent = null;

        int iterations = 0;
        while (iterations < MAX_ITERATIONS && !stopRequested) {
            iterations++;

            try {
                // Call LLM with tools
                LLMClient.ChatResponse response = llmClient.chatWithTools(messages, tools);

                // Output content
                if (response.content != null && !response.content.isEmpty()) {
                    String displayContent = formatAssistantText(response.content);
                    if (!displayContent.isEmpty()) {
                        onOutput.accept(displayContent);
                    }
                    lastAssistantContent = response.content;
                }

                // No tool calls = done
                if (!response.hasToolCalls()) {
                    logger.info("Agent finished after {} iterations", iterations);
                    break;
                }

                // Add assistant message with tool calls
                messages.add(LLMMessage.assistantWithToolCalls(response.toolCalls));

                // Execute tool calls
                for (LLMClient.ToolCall toolCall : response.toolCalls) {
                    String result = executeToolCall(mode, toolCall, onOutput);
                    messages.add(LLMMessage.toolResponse(toolCall.id, result));
                }

            } catch (Exception e) {
                logger.error("Error in agent loop", e);
                onOutput.accept("\n[LLM错误] " + formatError(e));
                if (mode == Mode.PLAY) {
                    stopRequested = true;
                }
                break;
            }
        }

        if (iterations >= MAX_ITERATIONS) {
            onOutput.accept("\n[Reached max iterations]");
        }

        // Save to history for continuity
        if (lastAssistantContent != null) {
            String userMessage;
            switch (mode) {
                case ANALYZE:
                    userMessage = "[User requested game state analysis]";
                    break;
                case PLAY:
                    userMessage = "[User requested AI to play]";
                    break;
                case CHAT:
                default:
                    userMessage = userInput;
                    break;
            }

            boolean needsSummarization = false;
            synchronized (historyLock) {
                chatHistory.add(LLMMessage.user(compactForHistory(userMessage)));
                chatHistory.add(LLMMessage.assistant(compactForHistory(lastAssistantContent)));
                logger.info("Chat history size: {} messages", chatHistory.size());
                needsSummarization = chatHistory.size() >= MAX_HISTORY_MESSAGES;
            }

            // Summarization outside lock to avoid blocking during network call
            if (needsSummarization) {
                summarizeChatHistory();
            }
        }

        return lastAssistantContent != null ? lastAssistantContent : "";
    }

    /**
     * Summarize chat history to reduce token usage.
     * Handles its own locking to avoid holding lock during network call.
     */
    private void summarizeChatHistory() {
        StringBuilder historyText = new StringBuilder();
        int keptMessageCount;

        // Step 1: Collect data and trim history within lock
        synchronized (historyLock) {
            if (chatHistory.size() < KEEP_RECENT_MESSAGES * 2) {
                return;
            }

            logger.info("Summarizing chat history ({} messages)...", chatHistory.size());

            if (historySummary != null) {
                historyText.append("Previous summary:\n").append(compactForPrompt(historySummary, MAX_HISTORY_SUMMARY_CHARS)).append("\n\n");
            }
            historyText.append("Recent conversation:\n");

            int summarizeEnd = chatHistory.size() - KEEP_RECENT_MESSAGES;
            for (int i = 0; i < summarizeEnd; i++) {
                LLMMessage msg = chatHistory.get(i);
                String role = msg.getRole().equals("user") ? "用户" : "AI";
                String content = compactForPrompt(msg.getContent(), MAX_HISTORY_CONTENT_CHARS);
                historyText.append(role).append(": ").append(content != null ? content : "").append("\n");
            }

            // Keep recent messages
            List<LLMMessage> recentMessages = new ArrayList<>(
                chatHistory.subList(summarizeEnd, chatHistory.size())
            );
            chatHistory.clear();
            chatHistory.addAll(recentMessages);
            keptMessageCount = chatHistory.size();
        }

        // Step 2: Call LLM for summarization OUTSIDE lock
        try {
            List<LLMMessage> summaryRequest = new ArrayList<>();
            summaryRequest.add(LLMMessage.system(
                "请简洁地总结以下对话内容。" +
                "重点记录：讨论的关键话题、重要的游戏决策、卡组构建策略。" +
                "控制在200字以内。只输出总结，不要额外文字。"
            ));
            summaryRequest.add(LLMMessage.user(historyText.toString()));

            String newSummary = llmClient.chat(summaryRequest);

            // Step 3: Update summary within lock
            synchronized (historyLock) {
                historySummary = compactForPrompt(newSummary, MAX_HISTORY_SUMMARY_CHARS);
            }

            logger.info("Summarization complete. Kept {} recent messages.", keptMessageCount);

        } catch (Exception e) {
            logger.error("Failed to summarize history", e);
            // History already trimmed, just log the error
        }
    }

    /**
     * Clear chat history and summary.
     */
    public void clearChatHistory() {
        synchronized (historyLock) {
            chatHistory.clear();
            historySummary = null;
        }
        logger.info("Chat history cleared");
    }

    private JsonArray buildToolList(Mode mode) {
        JsonArray tools = new JsonArray();

        // Always include builtin tools (state reading)
        for (int i = 0; i < builtinTools.getToolDefinitions().size(); i++) {
            tools.add(builtinTools.getToolDefinitions().get(i));
        }

        // Only include execute_actions in PLAY mode
        if (mode == Mode.PLAY) {
            tools.add(mcpClient.getExecuteActionsTool());
        }

        return tools;
    }

    private String buildSystemPrompt(Mode mode) {
        String basePrompt = config.getSystemPrompt();

        switch (mode) {
            case ANALYZE:
                return basePrompt + "\n\n" + config.getAnalyzePrompt();
            case PLAY:
                String memory = experienceMemory.loadStrategySummary();
                if (memory.isEmpty()) {
                    return basePrompt + "\n\n" + config.getPlayPrompt();
                }
                return basePrompt + "\n\n" + compactForPrompt(memory, MAX_LONG_MEMORY_CHARS) + "\n\n" + config.getPlayPrompt();
            case CHAT:
            default:
                return basePrompt;
        }
    }

    private String buildUserPrompt(Mode mode, String userInput) {
        switch (mode) {
            case ANALYZE:
                return "分析当前游戏状态并给出策略建议。先用工具查询状态，再给出建议。";
            case PLAY:
                return "开始游戏操作。先用 get_screen 查看当前界面，再根据界面类型执行相应操作。完成后说 'done'。";
            case CHAT:
                return userInput != null ? userInput : "你好";
            default:
                return "";
        }
    }

    private String executeToolCall(Mode mode, LLMClient.ToolCall toolCall, Consumer<String> onOutput) {
        String toolName = toolCall.name;
        JsonObject args = toolCall.arguments;

        logger.info("Executing tool: {} with args: {}", toolName, args);

        // Check if it's a builtin tool
        if (builtinTools.isBuiltinTool(toolName)) {
            String result = builtinTools.execute(toolName, args);
            logger.debug("Builtin tool result: {}", result);
            onOutput.accept("\n[工具] " + summarizeToolResult(toolName, result));
            return result;
        }

        // MCP tool (execute_actions)
        if (MCPClient.EXECUTE_ACTIONS.equals(toolName)) {
            // In ANALYZE mode, block action execution
            if (mode == Mode.ANALYZE) {
                return "{\"error\": \"Action execution not allowed in analyze mode\"}";
            }

            onOutput.accept("\n[执行] " + summarizeActions(args));

            if (args.has("actions") && args.get("actions").isJsonArray()) {
                JsonArray actions = args.getAsJsonArray("actions");
                MCPClient.ToolResult result = mcpClient.executeActions(actions);
                String resultStr = result.toString();
                onOutput.accept("\n[MCP] " + summarizeToolResult(toolName, resultStr));
                return resultStr;
            } else {
                return "{\"error\": \"Missing 'actions' parameter\"}";
            }
        }

        return "{\"error\": \"Unknown tool: " + toolName + "\"}";
    }

    /**
     * Get quick combat tip (simplified single-turn analysis).
     */
    public CompletableFuture<String> getQuickTip() {
        // Check if already running
        if (running) {
            return CompletableFuture.completedFuture("Agent is busy...");
        }

        return CompletableFuture.supplyAsync(() -> {
            // Double-check and set running flag
            synchronized (this) {
                if (running) {
                    return "Agent is busy...";
                }
                running = true;
            }

            try {
                if (!config.hasApiKey()) {
                    return "API key not configured.";
                }
                if (!builtinTools.getReader().isInCombat()) {
                    return "Not in combat.";
                }

                // Get combat state directly
                String combatState = builtinTools.execute(BuiltinTools.GET_COMBAT_STATE, null);

                // Simple prompt for quick tip
                List<LLMMessage> messages = new ArrayList<>();
                messages.add(LLMMessage.system(
                        "You are a Slay the Spire expert. Give a VERY brief suggestion (1-2 sentences) " +
                        "for what cards to play this turn. Focus on the most important action."
                ));
                messages.add(LLMMessage.user("Combat state:\n" + combatState + "\n\nWhat should I play?"));

                String tip = llmClient.chat(messages);

                // Save tip to history for context continuity
                if (tip != null && !tip.startsWith("Error:")) {
                    boolean needsSummarization = false;
                    synchronized (historyLock) {
                        chatHistory.add(LLMMessage.user(compactForHistory("[User requested quick combat tip]")));
                        chatHistory.add(LLMMessage.assistant(compactForHistory(tip)));
                        logger.info("Tip saved to history. Size: {} messages", chatHistory.size());
                        needsSummarization = chatHistory.size() >= MAX_HISTORY_MESSAGES;
                    }

                    if (needsSummarization) {
                        summarizeChatHistory();
                    }
                }

                return tip;
            } catch (Exception e) {
                logger.error("Error getting quick tip", e);
                return "Error: " + e.getMessage();
            } finally {
                running = false;
            }
        });
    }

    /**
     * Check if in game.
     */
    public boolean isInGame() {
        return builtinTools.getReader().isInGame();
    }

    /**
     * Check if in combat.
     */
    public boolean isInCombat() {
        return builtinTools.getReader().isInCombat();
    }

    private void recordExperience(String type, int runCount, int floor, String screenType, String decisionSummary) {
        experienceMemory.appendEvent(
                type,
                runCount,
                floor,
                screenType,
                decisionSummary,
                safeBuiltin(BuiltinTools.GET_GAME_STATE),
                safeBuiltin(BuiltinTools.GET_SCREEN),
                safeBuiltin(BuiltinTools.GET_DECK),
                safeBuiltin(BuiltinTools.GET_RELICS)
        );
    }

    private String safeBuiltin(String toolName) {
        try {
            return builtinTools.execute(toolName, null);
        } catch (Exception e) {
            logger.debug("Could not read {}", toolName, e);
            return "";
        }
    }

    private String formatError(Throwable throwable) {
        if (throwable == null) {
            return "未知错误";
        }
        Throwable root = throwable;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = root.getClass().getSimpleName();
        }
        return message;
    }

    private String formatAssistantText(String text) {
        String cleaned = text == null ? "" : text.trim();
        if (cleaned.isEmpty()) {
            return "";
        }
        if (cleaned.startsWith("Error:") || cleaned.startsWith("[Error") || cleaned.contains("LLM API error")) {
            return "错误: " + cleaned.replaceFirst("^\\[?Error:?\\]?\\s*", "");
        }
        if (cleaned.startsWith("{") || cleaned.startsWith("[")) {
            return summarizeJsonLike(cleaned);
        }
        return cleaned;
    }

    private String compactForHistory(String text) {
        return compactForPrompt(text, MAX_HISTORY_CONTENT_CHARS);
    }

    private String compactForPrompt(String text, int maxChars) {
        String cleaned = text == null ? "" : text.trim();
        cleaned = cleaned.replace("\r\n", "\n").replace('\r', '\n');
        if (cleaned.length() <= maxChars) {
            return cleaned;
        }
        return cleaned.substring(0, maxChars) + "...";
    }

    private List<LLMMessage> compactHistoryForPrompt(List<LLMMessage> source) {
        List<LLMMessage> result = new ArrayList<>();
        if (source == null || source.isEmpty()) {
            return result;
        }

        int start = Math.max(0, source.size() - KEEP_RECENT_MESSAGES * 2);
        for (int i = start; i < source.size(); i++) {
            LLMMessage msg = source.get(i);
            if (msg == null) {
                continue;
            }
            String content = compactForHistory(msg.getContent());
            if ("tool".equals(msg.getRole()) || "assistant".equals(msg.getRole())) {
                content = compactForPrompt(content, MAX_TOOL_RESULT_CHARS);
            }
            if (content.isEmpty()) {
                continue;
            }
            LLMMessage compacted = new LLMMessage(msg.getRole(), content);
            compacted.setRole(msg.getRole());
            result.add(compacted);
        }
        return result;
    }

    private String summarizeActions(JsonObject args) {
        if (args == null || !args.has("actions") || !args.get("actions").isJsonArray()) {
            return "无动作参数";
        }
        JsonArray actions = args.getAsJsonArray("actions");
        StringBuilder sb = new StringBuilder();
        int count = Math.min(actions.size(), 4);
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(" -> ");
            }
            JsonObject action = actions.get(i).getAsJsonObject();
            sb.append(describeAction(action));
        }
        if (actions.size() > count) {
            sb.append(" -> ...");
        }
        return sb.toString();
    }

    private String describeAction(JsonObject action) {
        if (action == null || !action.has("action")) {
            return "未知动作";
        }
        String type = action.get("action").getAsString();
        if ("play_card".equals(type)) {
            if (action.has("card_name")) {
                return "出牌 " + action.get("card_name").getAsString();
            }
            if (action.has("card_index")) {
                return "出牌 #" + action.get("card_index").getAsString();
            }
            if (action.has("card_id")) {
                return "出牌 " + action.get("card_id").getAsString();
            }
            return "出牌";
        }
        if ("choose".equals(type) && action.has("choice_index")) {
            return "选择 " + action.get("choice_index").getAsString();
        }
        if ("use_potion".equals(type) && action.has("potion_slot")) {
            return "使用药水 " + action.get("potion_slot").getAsString();
        }
        if ("discard_potion".equals(type) && action.has("potion_slot")) {
            return "丢弃药水 " + action.get("potion_slot").getAsString();
        }
        return type;
    }

    private String summarizeToolResult(String toolName, String text) {
        String cleaned = text == null ? "" : text.trim();
        if (cleaned.isEmpty()) {
            return toolName + " 完成";
        }
        if (cleaned.startsWith("{") || cleaned.startsWith("[")) {
            return compactForPrompt(summarizeJsonLike(cleaned), MAX_TOOL_RESULT_CHARS);
        }
        return compactForPrompt(cleaned, MAX_TOOL_RESULT_CHARS);
    }

    private String summarizeJsonLike(String text) {
        try {
            JsonObject obj = new JsonParser().parse(text).getAsJsonObject();
            if (obj.has("error")) {
                return "错误: " + obj.get("error").getAsString();
            }
            if (obj.has("message")) {
                StringBuilder sb = new StringBuilder(obj.get("message").getAsString());
                if (obj.has("success") && !obj.get("success").getAsBoolean()) {
                    sb.insert(0, "失败: ");
                }
                return sb.toString();
            }
            if (obj.has("screen_type")) {
                return "界面: " + obj.get("screen_type").getAsString();
            }
            if (obj.has("choices") && obj.get("choices").isJsonArray()) {
                return "选项数: " + obj.getAsJsonArray("choices").size();
            }
            if (obj.has("data") && obj.get("data").isJsonArray()) {
                return "模型数: " + obj.getAsJsonArray("data").size();
            }
            return "JSON 响应已接收";
        } catch (Exception ignored) {
            try {
                com.google.gson.JsonElement elem = new JsonParser().parse(text);
                if (elem.isJsonArray()) {
                    return "数组项数: " + elem.getAsJsonArray().size();
                }
            } catch (Exception ignoredToo) {
                // fall through
            }
            return text.length() > 180 ? text.substring(0, 180) + "..." : text;
        }
    }
}
