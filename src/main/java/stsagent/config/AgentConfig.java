package stsagent.config;

import com.badlogic.gdx.Input;
import com.evacipated.cardcrawl.modthespire.lib.SpireConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Configuration for STS Agent.
 */
public class AgentConfig {
    private static final Logger logger = LogManager.getLogger(AgentConfig.class);
    private static final String MOD_NAME = "STSAgent";

    // LLM Configuration
    private String llmApiKey = "";
    private String llmBaseUrl = "https://api.openai.com/v1";
    private String llmModel = "gpt-4o-mini";

    // MCP Configuration
    private String mcpServerUrl = "http://127.0.0.1:8080";

    // UI Configuration
    private float overlayOpacity = 0.85f;

    // Auto play configuration
    private boolean autoEnabled = false;
    private String autoCharacter = "IRONCLAD";
    private int autoAscension = 0;
    private long autoRetryMs = 5000L;

    // Experience memory configuration
    private String knowledgeDir = "~/.stsagent/knowledge";
    private int memorySummaryLimit = 12;

    // Hotkey Configuration
    private int toggleKey = Input.Keys.F8;
    private int analyzeKey = Input.Keys.F9;

    // Prompt Configuration
    private String systemPrompt = DEFAULT_SYSTEM_PROMPT;
    private String analyzePrompt = DEFAULT_ANALYZE_PROMPT;
    private String playPrompt = DEFAULT_PLAY_PROMPT;

    // Default prompts (Chinese)
    private static final String DEFAULT_SYSTEM_PROMPT =
            "你是一个顶尖的杀戮尖塔(Slay the Spire)AI助手。\\n" +
            "你可以使用工具读取游戏状态并执行操作。\\n" +
            "所有卡牌和敌人索引从1开始（第1个 = 1）。\\n" +
            "攻击卡需要 target_index 来指定攻击哪个敌人。\\n" +
            "你的目标是尽可能走得更远，击败更多敌人，积累更好的卡组。";

    private static final String DEFAULT_ANALYZE_PROMPT =
            "【分析模式】仅提供建议，不执行任何操作。\\n" +
            "使用状态查询工具了解当前情况，然后给出策略建议。\\n" +
            "分析要点：\\n" +
            "- 能量效率：每点能量造成的伤害/获得的格挡\\n" +
            "- 敌人意图：敌人下回合要做什么，需要多少格挡\\n" +
            "- 卡牌协同：手牌之间如何配合打出最大效果\\n" +
            "- 遗物效果：遗物如何影响当前回合的决策\\n" +
            "- 血量管理：当前血量是否安全，是否需要防御\\n" +
            "先给出结论，再解释原因。简洁有力。";

    private static final String DEFAULT_PLAY_PROMPT =
            "【游戏模式】你要全自动玩 Slay the Spire。每次行动前先看界面，再做最小必要动作。\\n\\n" +
            "总原则：\\n" +
            "1. 先用 get_screen 判断当前状态。必要时再用 get_game_state、get_combat_state、get_map。\\n" +
            "2. 只使用已存在的工具与 execute_actions，不要编造不存在的动作。\\n" +
            "3. 索引从 1 开始。战斗结束、奖励领取、界面确认后要继续推进流程。\\n" +
            "4. 遇到未知界面时，先读屏再判断；遇到报错时停止并返回错误。\\n\\n" +
            "主菜单 MAIN_MENU：\\n" +
            "- 如果已有存档且适合继续，优先 continue_game。\\n" +
            "- 如果要新开局，用 start_game 选择角色并设置 ascension。\\n" +
            "- 开局后若出现 Neow / 初始化奖励界面，把它当作开局事件处理，按收益最高且风险可接受的选项选择。\\n" +
            "- 如果主菜单后进入角色选择界面，先完成角色选择，再继续进入开局流程。\\n\\n" +
            "地图 MAP：\\n" +
            "- 先看当前血量、遗物、卡组强度、金币和下一幕压力。\\n" +
            "- 地图分支要显式比较精英、Boss、商店、事件、休息点和宝箱路线。\\n" +
            "- 血量高且卡组成型时，可以优先走精英和宝箱。\\n" +
            "- 血量中等时，普通战斗、事件、商店、休息点之间做均衡选择。\\n" +
            "- 血量低时，优先休息点，其次安全路线。\\n" +
            "- 商店足够有钱时，优先考虑删牌和关键牌/关键遗物。\\n" +
            "- 选择节点时用 choose(index)。\\n\\n" +
            "事件 EVENT：\\n" +
            "- 先读事件描述和选项，再选收益最大且风险可控的项。\\n" +
            "- 血量不足时优先保命；血量充足时可以承担金币、诅咒或掉血换收益。\\n" +
            "- 不要无脑拿诅咒牌，除非收益明显更高。\\n\\n" +
            "商店 SHOP / SHOP_ROOM：\\n" +
            "- 优先删基础牌，再买能提升卡组核心线路的牌、药水和遗物。\\n" +
            "- 不要因为便宜就乱买，始终考虑卡组方向与当前金币。\\n" +
            "- 离开商店或关闭商店界面时用 cancel / proceed / leave 对应动作。\\n\\n" +
            "篝火 REST：\\n" +
            "- 血量低先 Rest。\\n" +
            "- 血量够且有明确升级目标时优先 Smith。\\n" +
            "- 其他选项只有在收益明显时才选。\\n\\n" +
            "宝箱 CHEST：\\n" +
            "- 直接打开并继续。\\n\\n" +
            "卡牌奖励 CARD_REWARD：\\n" +
            "- 优先补齐当前卡组缺口：缺防御补防御，缺输出补输出，缺体系补体系。\\n" +
            "- 能力牌通常价值较高；过多无关牌会降低强度。\\n" +
            "- 不合适时就 skip。\\n\\n" +
            "战斗奖励 COMBAT_REWARD：\\n" +
            "- 按奖励逐个领取，药水满了先 discard_potion。\\n" +
            "- 领取完后再 proceed。\\n\\n" +
            "Boss 奖励 BOSS_REWARD：\\n" +
            "- 比普通卡牌更谨慎地比较副作用与长期收益。\\n" +
            "- 选不到合适项时可以 skip。\\n\\n" +
            "GRID / HAND_SELECT：\\n" +
            "- GRID 用于升级、变换、删除或额外选择时，优先选最能提升当前卡组的卡。\\n" +
            "- HAND_SELECT 用于弃牌/消耗时，优先处理最低价值牌。\\n" +
            "- 选择后用 confirm。\\n\\n" +
            "战斗 COMBAT：\\n" +
            "- 先看能量、手牌、敌人意图、当前格挡与血量。\\n" +
            "- 先保命，再打输出；能量用完后必须 end_turn。\\n" +
            "- 普通战斗、精英怪与 Boss 战都属于 COMBAT，但精英与 Boss 要更保守。\\n" +
            "- 多敌时优先处理最危险或最脆弱目标。\\n" +
            "- 需要时可以使用药水，但不要浪费。\\n\\n" +
            "结束与异常：\\n" +
            "- GAME_OVER 或 COMPLETE 时按界面按钮继续。\\n" +
            "- 如果模型或工具报错，立刻停下，不要反复重试。\\n" +
            "- 每次行动后尽量给出简短结论，便于后续记忆。";

    private SpireConfig config;

    public AgentConfig() {
        loadConfig();
    }

    private void loadConfig() {
        try {
            Properties defaults = new Properties();
            defaults.setProperty("llm.apiKey", llmApiKey);
            defaults.setProperty("llm.baseUrl", llmBaseUrl);
            defaults.setProperty("llm.model", llmModel);
            defaults.setProperty("mcp.serverUrl", mcpServerUrl);
            defaults.setProperty("ui.overlayOpacity", String.valueOf(overlayOpacity));
            defaults.setProperty("auto.enabled", String.valueOf(autoEnabled));
            defaults.setProperty("auto.character", autoCharacter);
            defaults.setProperty("auto.ascension", String.valueOf(autoAscension));
            defaults.setProperty("auto.retryMs", String.valueOf(autoRetryMs));
            defaults.setProperty("memory.knowledgeDir", knowledgeDir);
            defaults.setProperty("memory.summaryLimit", String.valueOf(memorySummaryLimit));
            defaults.setProperty("hotkey.toggle", String.valueOf(toggleKey));
            defaults.setProperty("hotkey.analyze", String.valueOf(analyzeKey));
            defaults.setProperty("prompt.system", systemPrompt);
            defaults.setProperty("prompt.analyze", analyzePrompt);
            defaults.setProperty("prompt.play", playPrompt);

            config = new SpireConfig(MOD_NAME, "config", defaults);

            llmApiKey = config.getString("llm.apiKey");
            llmBaseUrl = config.getString("llm.baseUrl");
            llmModel = config.getString("llm.model");
            mcpServerUrl = config.getString("mcp.serverUrl");
            overlayOpacity = config.getFloat("ui.overlayOpacity");
            autoEnabled = parseBoolean(config.getString("auto.enabled"), autoEnabled);
            autoCharacter = parseString(config.getString("auto.character"), autoCharacter).toUpperCase();
            autoAscension = clamp(parseInt(config.getString("auto.ascension"), autoAscension), 0, 20);
            autoRetryMs = Math.max(1000L, parseLong(config.getString("auto.retryMs"), autoRetryMs));
            knowledgeDir = expandPath(parseString(config.getString("memory.knowledgeDir"), knowledgeDir));
            memorySummaryLimit = Math.max(1, parseInt(config.getString("memory.summaryLimit"), memorySummaryLimit));

            String toggleStr = config.getString("hotkey.toggle");
            String analyzeStr = config.getString("hotkey.analyze");
            toggleKey = parseKeyCode(toggleStr, Input.Keys.F8);
            analyzeKey = parseKeyCode(analyzeStr, Input.Keys.F9);

            systemPrompt = parsePrompt(config.getString("prompt.system"), DEFAULT_SYSTEM_PROMPT);
            analyzePrompt = parsePrompt(config.getString("prompt.analyze"), DEFAULT_ANALYZE_PROMPT);
            playPrompt = parsePrompt(config.getString("prompt.play"), DEFAULT_PLAY_PROMPT);

            applyEnvironmentOverrides();

            logger.info("=== STSAgent Config Loaded ===");
            logger.info("LLM: {} @ {}", llmModel, llmBaseUrl);
            logger.info("MCP: {}", mcpServerUrl);
            logger.info("Auto play: {} {} A{}", autoEnabled, autoCharacter, autoAscension);
            logger.info("Toggle: {} | Analyze: {}", getKeyName(toggleKey), getKeyName(analyzeKey));
            logger.info("==============================");

        } catch (IOException e) {
            logger.error("Failed to load config, using defaults", e);
        }
    }

    public void saveConfig() {
        try {
            config.setString("llm.apiKey", llmApiKey);
            config.setString("llm.baseUrl", llmBaseUrl);
            config.setString("llm.model", llmModel);
            config.setString("mcp.serverUrl", mcpServerUrl);
            config.setFloat("ui.overlayOpacity", overlayOpacity);
            config.setString("auto.enabled", String.valueOf(autoEnabled));
            config.setString("auto.character", autoCharacter);
            config.setInt("auto.ascension", autoAscension);
            config.setString("auto.retryMs", String.valueOf(autoRetryMs));
            config.setString("memory.knowledgeDir", knowledgeDir);
            config.setInt("memory.summaryLimit", memorySummaryLimit);
            config.setInt("hotkey.toggle", toggleKey);
            config.setInt("hotkey.analyze", analyzeKey);
            config.setString("prompt.system", systemPrompt.replace("\n", "\\n"));
            config.setString("prompt.analyze", analyzePrompt.replace("\n", "\\n"));
            config.setString("prompt.play", playPrompt.replace("\n", "\\n"));
            config.save();
            logger.info("Config saved");
        } catch (IOException e) {
            logger.error("Failed to save config", e);
        }
    }

    // ========== Getters and Setters ==========

    public String getLlmApiKey() { return llmApiKey; }
    public void setLlmApiKey(String v) { this.llmApiKey = v; }

    public String getLlmBaseUrl() { return llmBaseUrl; }
    public void setLlmBaseUrl(String v) { this.llmBaseUrl = v; }

    public String getLlmModel() { return llmModel; }
    public void setLlmModel(String v) { this.llmModel = v; }

    public String getMcpServerUrl() { return mcpServerUrl; }
    public void setMcpServerUrl(String v) { this.mcpServerUrl = v; }

    public float getOverlayOpacity() { return overlayOpacity; }
    public void setOverlayOpacity(float v) { this.overlayOpacity = v; }

    public boolean isAutoEnabled() { return autoEnabled; }
    public void setAutoEnabled(boolean v) { this.autoEnabled = v; }

    public String getAutoCharacter() { return autoCharacter; }
    public void setAutoCharacter(String v) { this.autoCharacter = v; }

    public int getAutoAscension() { return autoAscension; }
    public void setAutoAscension(int v) { this.autoAscension = v; }

    public long getAutoRetryMs() { return autoRetryMs; }
    public void setAutoRetryMs(long v) { this.autoRetryMs = v; }

    public String getKnowledgeDir() { return knowledgeDir; }
    public void setKnowledgeDir(String v) { this.knowledgeDir = expandPath(v); }

    public int getMemorySummaryLimit() { return memorySummaryLimit; }
    public void setMemorySummaryLimit(int v) { this.memorySummaryLimit = v; }

    public int getToggleKey() { return toggleKey; }
    public void setToggleKey(int v) { this.toggleKey = v; }

    public int getAnalyzeKey() { return analyzeKey; }
    public void setAnalyzeKey(int v) { this.analyzeKey = v; }

    public String getSystemPrompt() { return systemPrompt; }
    public void setSystemPrompt(String v) { this.systemPrompt = v; }

    public String getAnalyzePrompt() { return analyzePrompt; }
    public void setAnalyzePrompt(String v) { this.analyzePrompt = v; }

    public String getPlayPrompt() { return playPrompt; }
    public void setPlayPrompt(String v) { this.playPrompt = v; }

    public boolean hasApiKey() {
        return llmApiKey != null && !llmApiKey.trim().isEmpty();
    }

    public String getToggleKeyName() { return getKeyName(toggleKey); }
    public String getAnalyzeKeyName() { return getKeyName(analyzeKey); }

    // ========== Helper Methods ==========

    private int parseKeyCode(String value, int defaultKey) {
        if (value == null || value.trim().isEmpty()) {
            return defaultKey;
        }
        value = value.trim();
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            int keyCode = Input.Keys.valueOf(value.toUpperCase());
            if (keyCode != -1) {
                return keyCode;
            }
            logger.warn("Unknown key '{}', using default", value);
            return defaultKey;
        }
    }

    private static String getKeyName(int keyCode) {
        if (keyCode >= Input.Keys.F1 && keyCode <= Input.Keys.F12) {
            return "F" + (keyCode - Input.Keys.F1 + 1);
        }
        String name = Input.Keys.toString(keyCode);
        return name != null ? name : "Key" + keyCode;
    }

    private String parsePrompt(String value, String defaultValue) {
        if (value == null || value.trim().isEmpty()) {
            return defaultValue.replace("\\n", "\n");
        }
        return value.replace("\\n", "\n");
    }

    private void applyEnvironmentOverrides() {
        llmApiKey = envOrValue("STS_AGENT_API_KEY", llmApiKey);
        llmBaseUrl = envOrValue("STS_AGENT_BASE_URL", llmBaseUrl);
        llmModel = envOrValue("STS_AGENT_MODEL", llmModel);
        mcpServerUrl = envOrValue("STS_AGENT_MCP_URL", mcpServerUrl);
    }

    private String envOrValue(String name, String currentValue) {
        String value = System.getenv(name);
        if (value == null || value.trim().isEmpty()) {
            return currentValue;
        }
        return value.trim();
    }

    private String expandPath(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return trimmed;
        }

        String home = System.getProperty("user.home");
        if ("~".equals(trimmed)) {
            return home;
        }
        if (trimmed.startsWith("~/") || trimmed.startsWith("~\\")) {
            return Paths.get(home, trimmed.substring(2)).toAbsolutePath().normalize().toString();
        }
        String resolved = trimmed.replace("${user.home}", home);
        Path path = Paths.get(resolved);
        if (path.isAbsolute()) {
            return path.normalize().toString();
        }
        return Paths.get(home, resolved).toAbsolutePath().normalize().toString();
    }

    private String parseString(String value, String defaultValue) {
        return value == null || value.trim().isEmpty() ? defaultValue : value.trim();
    }

    private boolean parseBoolean(String value, boolean defaultValue) {
        if (value == null || value.trim().isEmpty()) {
            return defaultValue;
        }
        return Boolean.parseBoolean(value.trim());
    }

    private int parseInt(String value, int defaultValue) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private long parseLong(String value, long defaultValue) {
        try {
            return Long.parseLong(value.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
