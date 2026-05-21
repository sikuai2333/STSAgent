package stsagent.agent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * 长期经验记忆。
 *
 * 这里不训练模型参数，而是把战斗与楼层结果写入本地经验库，
 * 再把最近经验摘要注入下一次决策提示词中。
 */
public class ExperienceMemory {
    private static final Logger logger = LogManager.getLogger(ExperienceMemory.class);

    private final Path knowledgeDir;
    private final Path eventLogPath;
    private final Path summaryPath;
    private final int summaryLimit;
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();

    public ExperienceMemory(String knowledgeDir, int summaryLimit) {
        this.knowledgeDir = Paths.get(knowledgeDir);
        this.eventLogPath = this.knowledgeDir.resolve("experience.jsonl");
        this.summaryPath = this.knowledgeDir.resolve("strategy-memory.md");
        this.summaryLimit = Math.max(1, summaryLimit);
    }

    public void appendEvent(String type,
                            int runCount,
                            int floor,
                            String screenType,
                            String decisionSummary,
                            String gameState,
                            String screenState,
                            String deck,
                            String relics) {
        try {
            ensureDirectory();

            JsonObject event = new JsonObject();
            event.addProperty("timestamp", now());
            event.addProperty("type", value(type));
            event.addProperty("run", runCount);
            event.addProperty("floor", floor);
            event.addProperty("screen", value(screenType));
            event.addProperty("decision", compact(decisionSummary, 1200));
            event.addProperty("game_state", compact(gameState, 2000));
            event.addProperty("screen_state", compact(screenState, 2000));
            event.addProperty("deck", compact(deck, 2000));
            event.addProperty("relics", compact(relics, 1200));

            Files.write(
                    eventLogPath,
                    Collections.singletonList(gson.toJson(event)),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
            refreshSummary();
        } catch (IOException e) {
            logger.warn("Failed to append experience event", e);
        }
    }

    public Path saveRunReport(int runCount,
                              int totalFloors,
                              String historySummary,
                              String gameState,
                              String deck,
                              String relics) throws IOException {
        ensureDirectory();

        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        Path reportPath = knowledgeDir.resolve("run_" + runCount + "_" + timestamp + ".md");

        StringBuilder content = new StringBuilder();
        content.append("# 杀戮尖塔 第").append(runCount).append("局\n\n");
        content.append("**日期:** ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append("\n");
        content.append("**到达层数:** ").append(totalFloors).append("\n\n");

        content.append("## 历史经验摘要\n\n");
        String strategySummary = loadStrategySummary();
        content.append(strategySummary.isEmpty() ? "暂无历史经验。\n" : strategySummary).append("\n\n");

        content.append("## AI决策总结\n\n");
        content.append(value(historySummary)).append("\n\n");

        content.append("## 最终状态\n\n```json\n").append(value(gameState)).append("\n```\n\n");
        content.append("## 卡组\n\n```json\n").append(value(deck)).append("\n```\n\n");
        content.append("## 遗物\n\n```json\n").append(value(relics)).append("\n```\n\n");
        content.append("---\n*由 STS Agent 自动生成*\n");

        Files.write(reportPath, content.toString().getBytes(StandardCharsets.UTF_8));
        return reportPath;
    }

    public String loadStrategySummary() {
        try {
            if (!Files.exists(summaryPath)) {
                refreshSummary();
            }
            if (!Files.exists(summaryPath)) {
                return "";
            }
            byte[] bytes = Files.readAllBytes(summaryPath);
            return new String(bytes, StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            logger.warn("Failed to load strategy summary", e);
            return "";
        }
    }

    private void refreshSummary() throws IOException {
        ensureDirectory();
        List<String> lines = readTail(eventLogPath, summaryLimit);
        if (lines.isEmpty()) {
            return;
        }

        StringBuilder summary = new StringBuilder();
        summary.append("以下是过去战斗和楼层留下的经验，后续决策必须参考：\n");

        for (String line : lines) {
            JsonObject event = parseEvent(line);
            if (event == null) {
                continue;
            }
            String type = getString(event, "type");
            int floor = getInt(event, "floor");
            String screen = getString(event, "screen");
            String decision = compact(getString(event, "decision"), 220);
            String gameState = compact(getString(event, "game_state"), 180);

            summary.append("- [").append(type).append("]");
            if (floor > 0) {
                summary.append(" F").append(floor);
            }
            if (!screen.isEmpty()) {
                summary.append(" ").append(screen);
            }
            if (!gameState.isEmpty()) {
                summary.append(" 状态: ").append(oneLine(gameState));
            }
            if (!decision.isEmpty()) {
                summary.append(" 决策: ").append(oneLine(decision));
            }
            summary.append("\n");
        }

        Files.write(summaryPath, summary.toString().getBytes(StandardCharsets.UTF_8));
    }

    private JsonObject parseEvent(String line) {
        try {
            return new JsonParser().parse(line).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    private List<String> readTail(Path path, int limit) throws IOException {
        if (!Files.exists(path)) {
            return Collections.emptyList();
        }
        List<String> all = Files.readAllLines(path, StandardCharsets.UTF_8);
        int start = Math.max(0, all.size() - limit);
        return new ArrayList<>(all.subList(start, all.size()));
    }

    private void ensureDirectory() throws IOException {
        Files.createDirectories(knowledgeDir);
    }

    private String now() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
    }

    private String value(String value) {
        return value == null ? "" : value;
    }

    private String compact(String value, int maxLength) {
        String result = value(value).trim();
        if (result.length() <= maxLength) {
            return result;
        }
        return result.substring(0, maxLength) + "...";
    }

    private String oneLine(String value) {
        return value(value).replace('\n', ' ').replace('\r', ' ').trim();
    }

    private String getString(JsonObject object, String key) {
        if (!object.has(key) || object.get(key).isJsonNull()) {
            return "";
        }
        return object.get(key).getAsString();
    }

    private int getInt(JsonObject object, String key) {
        if (!object.has(key) || object.get(key).isJsonNull()) {
            return 0;
        }
        try {
            return object.get(key).getAsInt();
        } catch (Exception e) {
            return 0;
        }
    }
}
