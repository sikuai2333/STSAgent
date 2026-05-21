package stsagent.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.helpers.FontHelper;
import com.megacrit.cardcrawl.helpers.ImageMaster;
import com.megacrit.cardcrawl.helpers.input.InputHelper;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import stsagent.agent.Agent;
import stsagent.config.AgentConfig;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Chat overlay with STS-themed visuals.
 */
public class ChatOverlay {
    private static final Logger logger = LogManager.getLogger(ChatOverlay.class);

    // Layout
    private static final float WIDTH = 500f * Settings.scale;
    private static final float HEIGHT = 560f * Settings.scale;
    private static final float PAD = 14f * Settings.scale;

    // Window position (draggable)
    private float windowX = Settings.WIDTH - WIDTH - 30f * Settings.scale;
    private float windowY = (Settings.HEIGHT - HEIGHT) / 2f;

    // Theme Colors
    private static final Color BG_OUTER = new Color(0.02f, 0.02f, 0.04f, 0.75f);
    private static final Color BG_INNER = new Color(0.05f, 0.05f, 0.08f, 0.70f);
    private static final Color HEADER_BG = new Color(0.06f, 0.08f, 0.12f, 0.85f);

    private static final Color GOLD = new Color(0.95f, 0.80f, 0.30f, 1f);
    private static final Color CYAN = new Color(0.3f, 0.85f, 0.95f, 1f);
    private static final Color CYAN_DIM = new Color(0.2f, 0.5f, 0.6f, 0.4f);
    private static final Color CYAN_GLOW = new Color(0.2f, 0.7f, 0.8f, 0.15f);

    private static final Color USER_BG = new Color(0.15f, 0.25f, 0.40f, 0.90f);
    private static final Color USER_BORDER = new Color(0.3f, 0.5f, 0.7f, 0.6f);
    private static final Color AI_BG = new Color(0.12f, 0.14f, 0.20f, 0.90f);
    private static final Color AI_BORDER = new Color(0.4f, 0.35f, 0.5f, 0.5f);
    private static final Color SYS_BG = new Color(0.10f, 0.10f, 0.08f, 0.85f);
    private static final Color SYS_BORDER = new Color(0.5f, 0.45f, 0.2f, 0.4f);
    private static final Color LINE_NEUTRAL = new Color(0.95f, 0.95f, 0.98f, 1f);
    private static final Color LINE_SUCCESS = new Color(0.42f, 0.96f, 0.58f, 1f);
    private static final Color LINE_IMPORTANT = new Color(0.74f, 0.56f, 1.00f, 1f);
    private static final Color LINE_ERROR = new Color(1.00f, 0.48f, 0.48f, 1f);
    private static final Color LINE_MUTED = new Color(0.72f, 0.74f, 0.80f, 1f);

    private static final Color BTN_BG = new Color(0.12f, 0.12f, 0.16f, 0.95f);
    private static final Color BTN_HOVER = new Color(0.18f, 0.22f, 0.30f, 0.98f);
    private static final Color BTN_BORDER = new Color(0.35f, 0.35f, 0.40f, 0.7f);
    private static final int MAX_UI_MESSAGES = 30;
    private static final int MAX_DISPLAY_LINES = 10;
    private static final int MAX_DISPLAY_LINE_CHARS = 160;
    private static final int MAX_DISPLAY_TEXT_CHARS = 1400;

    private final Agent agent;
    private final List<Msg> messages = new ArrayList<>();
    private final StringBuilder input = new StringBuilder();
    private final GlyphLayout gl = new GlyphLayout();

    private boolean visible = false;
    private boolean focused = true;
    private int scroll = 0;
    private int hoverBtn = -1;
    private float animTimer = 0f;

    private volatile boolean streaming = false;
    private final StringBuilder streamBuf = new StringBuilder();
    private int streamingMessageIndex = -1;

    private boolean escHeld, enterHeld, vHeld, bsHeld, ctrlEnterHeld;
    private long lastBs = 0;
    private volatile boolean settingsDialogOpen = false;

    // Drag state
    private boolean dragging = false;
    private float dragOffsetX = 0;
    private float dragOffsetY = 0;

    public ChatOverlay(Agent agent) {
        this.agent = agent;
        addSys("AI助手已就绪 - F8切换面板");
        addSys("[Play] 自动爬塔  [Analyze] 状态分析  [Ctrl+Enter] 中文输入  [设置] AI参数");
    }

    public void show() { visible = true; focused = true; scroll = 0; }
    public void hide() { visible = false; }
    public void toggle() { if (visible) hide(); else show(); }
    public boolean isCapturingInput() { return visible && focused; }
    public boolean isVisible() { return visible; }

    public void update() {
        if (!visible) return;
        animTimer += Gdx.graphics.getDeltaTime();
        handleKeys();
        handleMouse();
    }

    private void handleKeys() {
        if (!focused) return;

        boolean ctrl = Gdx.input.isKeyPressed(Input.Keys.CONTROL_LEFT) ||
                       Gdx.input.isKeyPressed(Input.Keys.CONTROL_RIGHT);
        boolean shift = Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) ||
                        Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT);

        if (Gdx.input.isKeyPressed(Input.Keys.ESCAPE)) {
            if (!escHeld) { escHeld = true; hide(); }
        } else escHeld = false;

        if (ctrl && Gdx.input.isKeyPressed(Input.Keys.ENTER)) {
            if (!ctrlEnterHeld) { ctrlEnterHeld = true; openCJK(); }
        } else if (!Gdx.input.isKeyPressed(Input.Keys.ENTER)) ctrlEnterHeld = false;

        if (!ctrl && Gdx.input.isKeyPressed(Input.Keys.ENTER)) {
            if (!enterHeld) {
                enterHeld = true;
                if (input.length() > 0) {
                    send(input.toString());
                    input.setLength(0);
                }
            }
        } else if (!Gdx.input.isKeyPressed(Input.Keys.ENTER)) enterHeld = false;

        if (ctrl && Gdx.input.isKeyPressed(Input.Keys.V)) {
            if (!vHeld) { vHeld = true; paste(); }
        } else if (!Gdx.input.isKeyPressed(Input.Keys.V)) vHeld = false;

        if (ctrl && Gdx.input.isKeyJustPressed(Input.Keys.A)) input.setLength(0);

        if (Gdx.input.isKeyPressed(Input.Keys.BACKSPACE)) {
            long now = System.currentTimeMillis();
            if (!bsHeld || now - lastBs > 70) {
                if (input.length() > 0) input.deleteCharAt(input.length() - 1);
                lastBs = now;
            }
            bsHeld = true;
        } else bsHeld = false;

        for (int k = Input.Keys.A; k <= Input.Keys.Z; k++) {
            if (Gdx.input.isKeyJustPressed(k)) {
                char c = (char)('a' + k - Input.Keys.A);
                input.append(shift ? Character.toUpperCase(c) : c);
            }
        }

        char[] shiftNums = {')', '!', '@', '#', '$', '%', '^', '&', '*', '('};
        for (int k = Input.Keys.NUM_0; k <= Input.Keys.NUM_9; k++) {
            if (Gdx.input.isKeyJustPressed(k)) {
                int n = k - Input.Keys.NUM_0;
                input.append(shift ? shiftNums[n] : (char)('0' + n));
            }
        }

        if (Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) input.append(' ');
        if (Gdx.input.isKeyJustPressed(Input.Keys.PERIOD)) input.append(shift ? '>' : '.');
        if (Gdx.input.isKeyJustPressed(Input.Keys.COMMA)) input.append(shift ? '<' : ',');
        if (Gdx.input.isKeyJustPressed(Input.Keys.SLASH)) input.append(shift ? '?' : '/');
        if (Gdx.input.isKeyJustPressed(Input.Keys.MINUS)) input.append(shift ? '_' : '-');
        if (Gdx.input.isKeyJustPressed(Input.Keys.SEMICOLON)) input.append(shift ? ':' : ';');
        if (Gdx.input.isKeyJustPressed(Input.Keys.APOSTROPHE)) input.append(shift ? '"' : '\'');
    }

    private void handleMouse() {
        float mx = InputHelper.mX, my = InputHelper.mY;

        // Header area for dragging
        float headerH = 40f * Settings.scale;
        float headerY = windowY + HEIGHT - headerH;

        // Handle dragging
        if (InputHelper.justClickedLeft) {
            if (mx >= windowX && mx <= windowX + WIDTH && my >= headerY && my <= headerY + headerH) {
                // Start drag from header
                dragging = true;
                dragOffsetX = mx - windowX;
                dragOffsetY = my - windowY;
            }
        }

        if (dragging) {
            if (InputHelper.isMouseDown) {
                // Update position while dragging
                windowX = mx - dragOffsetX;
                windowY = my - dragOffsetY;

                // Clamp to screen bounds
                windowX = Math.max(0, Math.min(windowX, Settings.WIDTH - WIDTH));
                windowY = Math.max(0, Math.min(windowY, Settings.HEIGHT - HEIGHT));
            } else {
                // Stop dragging when mouse released
                dragging = false;
            }
            return; // Don't process other clicks while dragging
        }

        float inputY = windowY + PAD;
        float btnY = inputY + 40f * Settings.scale + PAD;
        float btnW = (WIDTH - PAD * 6) / 5;
        float btnH = 32f * Settings.scale;

        hoverBtn = -1;
        for (int i = 0; i < 5; i++) {
            float bx = windowX + PAD + i * (btnW + PAD);
            if (mx >= bx && mx <= bx + btnW && my >= btnY && my <= btnY + btnH) {
                hoverBtn = i;
            }
        }

        if (InputHelper.justClickedLeft) {
            if (hoverBtn == 0) playAgent();
            else if (hoverBtn == 1) analyze();
            else if (hoverBtn == 2) tip();
            else if (hoverBtn == 3) clear();
            else if (hoverBtn == 4) openSettings();
        }

        float msgBot = btnY + btnH + PAD;
        float msgTop = windowY + HEIGHT - 48f * Settings.scale - PAD;
        if (mx >= windowX && mx <= windowX + WIDTH && my >= msgBot && my <= msgTop) {
            // Scroll by lines (3 lines per scroll step)
            if (InputHelper.scrolledUp) scroll = Math.max(0, scroll + 3);
            if (InputHelper.scrolledDown) scroll = Math.max(0, scroll - 3);
        }
    }

    public void render(SpriteBatch sb) {
        if (!visible) return;

        drawGlow(sb, windowX, windowY, WIDTH, HEIGHT, CYAN_GLOW, 12f * Settings.scale);
        drawRect(sb, windowX, windowY, WIDTH, HEIGHT, BG_OUTER);
        drawRect(sb, windowX + 3f * Settings.scale, windowY + 3f * Settings.scale,
                WIDTH - 6f * Settings.scale, HEIGHT - 6f * Settings.scale, BG_INNER);
        drawGlowBorder(sb, windowX, windowY, WIDTH, HEIGHT, CYAN_DIM, 2f * Settings.scale);
        drawBorder(sb, windowX, windowY, WIDTH, HEIGHT, CYAN);

        renderHeader(sb);

        float inputY = windowY + PAD;
        float btnY = inputY + 40f * Settings.scale + PAD;
        float msgBot = btnY + 32f * Settings.scale + PAD * 0.5f;
        float msgTop = windowY + HEIGHT - 44f * Settings.scale - PAD;

        renderMsgs(sb, msgBot, msgTop);
        renderBtns(sb, btnY);
        renderInput(sb, inputY);
        renderCursor(sb);
    }

    private void renderHeader(SpriteBatch sb) {
        float headerH = 40f * Settings.scale;
        float headerY = windowY + HEIGHT - headerH;

        drawRect(sb, windowX, headerY, WIDTH, headerH, HEADER_BG);
        drawRect(sb, windowX, headerY, WIDTH, 1f * Settings.scale, CYAN_DIM);

        float titleX = windowX + PAD;
        float titleY = headerY + headerH * 0.5f + 7f * Settings.scale;
        FontHelper.renderFontLeft(sb, FontHelper.tipBodyFont, "AI Assistant", titleX, titleY, GOLD);

        renderStatus(sb, headerY, headerH);
    }

    private void renderStatus(SpriteBatch sb, float headerY, float headerH) {
        float statusX = windowX + WIDTH - PAD - 75f * Settings.scale;
        float statusY = headerY + headerH * 0.5f;

        float pulse = (float) Math.sin(animTimer * 4) * 0.3f + 0.7f;
        Color dotColor;
        String statusText;

        if (streaming) {
            dotColor = new Color(1f, 0.8f, 0.2f, pulse);
            statusText = "Thinking...";
        } else {
            dotColor = new Color(0.3f, 0.95f, 0.5f, 0.95f);
            statusText = "Ready";
        }

        float dotSize = 6f * Settings.scale;
        drawRect(sb, statusX - dotSize/2, statusY - dotSize/2, dotSize, dotSize, dotColor);

        if (streaming) {
            Color glowColor = new Color(1f, 0.8f, 0.2f, pulse * 0.25f);
            float glowSize = dotSize * 2f;
            drawRect(sb, statusX - glowSize/2, statusY - glowSize/2, glowSize, glowSize, glowColor);
        }

        FontHelper.renderFontLeft(sb, FontHelper.tipBodyFont, statusText,
                statusX + dotSize, statusY + 7f * Settings.scale,
                streaming ? Color.YELLOW : Color.GREEN);
    }

    private void renderMsgs(SpriteBatch sb, float bot, float top) {
        float lineH = 26f * Settings.scale;
        float maxW = WIDTH - PAD * 5;
        float msgGap = 10f * Settings.scale;

        // 先将每条消息展开为“逻辑行 + 物理换行”，避免一大段文本挤在一起
        List<List<DisplayLine>> allLines = new ArrayList<>();
        List<Float> msgHeights = new ArrayList<>();
        float totalHeight = 0;

        for (Msg m : messages) {
            List<DisplayLine> lines = expandMessageLines(m, maxW);
            allLines.add(lines);
            float msgH = lines.size() * lineH + PAD * 1.5f;
            msgHeights.add(msgH);
            totalHeight += msgH + msgGap;
        }

        float viewHeight = top - bot;
        float maxScroll = Math.max(0, totalHeight - viewHeight);
        float scrollOffset = Math.min(scroll * lineH, maxScroll);

        // Clamp scroll
        if (scrollOffset > maxScroll) {
            scroll = (int)(maxScroll / lineH);
            scrollOffset = maxScroll;
        }

        sb.flush();
        Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
        Gdx.gl.glScissor((int) windowX, (int) bot, (int) WIDTH, (int) viewHeight);

        // Render from newest (bottom) to oldest (top)
        float y = bot - scrollOffset;

        for (int idx = messages.size() - 1; idx >= 0; idx--) {
            Msg m = messages.get(idx);
            List<DisplayLine> lines = allLines.get(idx);
            float msgH = msgHeights.get(idx);

            // Skip if completely below view
            if (y + msgH < bot) {
                y += msgH + msgGap;
                continue;
            }
            // Stop if completely above view
            if (y > top) break;

            // Draw message background
            drawRect(sb, windowX + PAD + 2f * Settings.scale, y - 2f * Settings.scale,
                    WIDTH - PAD * 2.5f, msgH, new Color(0, 0, 0, 0.3f));
            drawRect(sb, windowX + PAD, y, WIDTH - PAD * 2.5f, msgH, m.bg);
            drawRect(sb, windowX + PAD, y, 3f * Settings.scale, msgH, m.border);

            // Draw text lines
            float ty = y + msgH - lineH * 0.7f;
            for (DisplayLine line : lines) {
                if (ty >= bot - lineH && ty <= top + lineH) {
                    FontHelper.renderFontLeft(sb, FontHelper.tipBodyFont, line.text,
                            windowX + PAD * 2, ty, line.color);
                }
                ty -= lineH;
            }

            y += msgH + msgGap;
        }

        // Streaming message
        if (streaming && streamBuf.length() > 0) {
            String txt;
            synchronized (streamBuf) {
                txt = streamBuf.toString();
            }
            List<DisplayLine> lines = formatForDisplay(txt, ResponseKind.AI);
            float msgH = lines.size() * lineH + PAD * 1.5f;

            if (y > bot - msgH && y < top) {
                float glow = (float) Math.sin(animTimer * 4) * 0.2f + 0.5f;
                Color animBorder = new Color(0.8f, 0.6f, 0.2f, glow);

                drawRect(sb, windowX + PAD, y, WIDTH - PAD * 2.5f, msgH, AI_BG);
                drawRect(sb, windowX + PAD, y, 3f * Settings.scale, msgH, animBorder);

                float ty = y + msgH - lineH * 0.7f;
                for (DisplayLine line : lines) {
                    if (ty >= bot - lineH && ty <= top + lineH) {
                        FontHelper.renderFontLeft(sb, FontHelper.tipBodyFont, line.text,
                                windowX + PAD * 2, ty, line.color);
                    }
                    ty -= lineH;
                }
            }
        }

        sb.flush();
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);

        // Scrollbar
        if (totalHeight > viewHeight) {
            float barX = windowX + WIDTH - 8f * Settings.scale;
            drawRect(sb, barX, bot, 4f * Settings.scale, viewHeight, new Color(0.2f, 0.2f, 0.25f, 0.5f));

            float thumbH = Math.max(20f * Settings.scale, viewHeight * viewHeight / totalHeight);
            float scrollRange = viewHeight - thumbH;
            float ratio = scrollOffset / maxScroll;
            float thumbY = bot + scrollRange * (1 - ratio);
            drawRect(sb, barX, thumbY, 4f * Settings.scale, thumbH, CYAN_DIM);
        }
    }

    private void renderBtns(SpriteBatch sb, float y) {
        String firstLabel = agent.isRunning() ? "停止" : "游戏";
        String[] labels = {firstLabel, "分析", "提示", "清空", "设置"};
        float btnW = (WIDTH - PAD * 6) / 5;
        float btnH = 32f * Settings.scale;

        for (int i = 0; i < 5; i++) {
            float bx = windowX + PAD + i * (btnW + PAD);
            boolean hover = hoverBtn == i;
            boolean isRunning = (i == 0 && agent.isRunning());

            if (hover || isRunning) {
                Color glowColor = isRunning ? new Color(0.8f, 0.2f, 0.2f, 0.15f) : CYAN_GLOW;
                drawGlow(sb, bx, y, btnW, btnH, glowColor, 4f * Settings.scale);
            }

            Color bgColor = isRunning ? new Color(0.25f, 0.12f, 0.12f, 0.95f) : (hover ? BTN_HOVER : BTN_BG);
            Color borderColor = isRunning ? new Color(0.8f, 0.3f, 0.3f, 0.7f) : (hover ? CYAN : BTN_BORDER);
            drawRect(sb, bx, y, btnW, btnH, bgColor);
            drawBorder(sb, bx, y, btnW, btnH, borderColor);

            gl.setText(FontHelper.tipBodyFont, labels[i]);
            float tx = bx + (btnW - gl.width) / 2;
            float ty = y + btnH / 2 + gl.height / 2;

            Color textColor = isRunning ? new Color(1f, 0.6f, 0.6f, 1f) : (hover ? Color.WHITE : new Color(0.75f, 0.75f, 0.8f, 1f));
            FontHelper.tipBodyFont.setColor(textColor);
            FontHelper.tipBodyFont.draw(sb, labels[i], tx, ty);
        }
    }

    private void renderInput(SpriteBatch sb, float y) {
        float h = 40f * Settings.scale;

        if (focused) {
            drawGlow(sb, windowX + PAD, y, WIDTH - PAD * 2, h, CYAN_GLOW, 4f * Settings.scale);
        }

        drawRect(sb, windowX + PAD, y, WIDTH - PAD * 2, h, new Color(0.08f, 0.08f, 0.12f, 0.95f));
        drawBorder(sb, windowX + PAD, y, WIDTH - PAD * 2, h, focused ? CYAN : BTN_BORDER);

        String text = input.toString();
        boolean showCursor = focused && System.currentTimeMillis() % 800 < 400;

        gl.setText(FontHelper.tipBodyFont, text);
        float maxW = WIDTH - PAD * 4;
        while (gl.width > maxW - 10f * Settings.scale && text.length() > 4) {
            text = "..." + text.substring(4);
            gl.setText(FontHelper.tipBodyFont, text);
        }

        float ty = y + h / 2 + FontHelper.tipBodyFont.getLineHeight() * 0.35f;
        float textX = windowX + PAD * 1.5f;

        if (text.isEmpty()) {
            FontHelper.tipBodyFont.setColor(new Color(0.4f, 0.4f, 0.45f, 0.8f));
            FontHelper.tipBodyFont.draw(sb, "输入消息，或 Ctrl+Enter 打开中文输入...", textX, ty);
            if (showCursor) {
                drawRect(sb, textX, y + 8f * Settings.scale, 2f * Settings.scale, h - 16f * Settings.scale, CYAN);
            }
        } else {
            FontHelper.tipBodyFont.setColor(Color.WHITE);
            FontHelper.tipBodyFont.draw(sb, text, textX, ty);
            if (showCursor) {
                gl.setText(FontHelper.tipBodyFont, text);
                drawRect(sb, textX + gl.width + 2f * Settings.scale, y + 8f * Settings.scale,
                        2f * Settings.scale, h - 16f * Settings.scale, CYAN);
            }
        }
    }

    private void renderCursor(SpriteBatch sb) {
        float mx = InputHelper.mX, my = InputHelper.mY;
        if (mx >= windowX - 30 && mx <= windowX + WIDTH + 30 && my >= windowY - 30 && my <= windowY + HEIGHT + 30) {
            float size = 10f * Settings.scale;
            drawRect(sb, mx - 1f * Settings.scale, my - size, 2f * Settings.scale, size * 2, CYAN);
            drawRect(sb, mx - size, my - 1f * Settings.scale, size * 2, 2f * Settings.scale, CYAN);
            drawRect(sb, mx - 2f * Settings.scale, my - 2f * Settings.scale, 4f * Settings.scale, 4f * Settings.scale, Color.WHITE);
        }
    }

    // Drawing helpers
    private void drawRect(SpriteBatch sb, float x, float y, float w, float h, Color c) {
        sb.setColor(c);
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x, y, w, h);
    }

    private void drawBorder(SpriteBatch sb, float x, float y, float w, float h, Color c) {
        sb.setColor(c);
        float t = 1f * Settings.scale;
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x, y, w, t);
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x, y + h - t, w, t);
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x, y, t, h);
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x + w - t, y, t, h);
    }

    private void drawGlow(SpriteBatch sb, float x, float y, float w, float h, Color c, float size) {
        sb.setColor(c);
        for (float i = size; i > 0; i -= 2f * Settings.scale) {
            float alpha = c.a * (1f - i / size) * 0.5f;
            sb.setColor(c.r, c.g, c.b, alpha);
            sb.draw(ImageMaster.WHITE_SQUARE_IMG, x - i, y - i, w + i * 2, h + i * 2);
        }
    }

    private void drawGlowBorder(SpriteBatch sb, float x, float y, float w, float h, Color c, float t) {
        sb.setColor(c);
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x - t, y - t, w + t * 2, t * 2);
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x - t, y + h - t, w + t * 2, t * 2);
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x - t, y, t * 2, h);
        sb.draw(ImageMaster.WHITE_SQUARE_IMG, x + w - t, y, t * 2, h);
    }

    // Text processing
    private String cleanMarkdown(String text) {
        if (text == null) return "";
        text = text.replaceAll("```[\\s\\S]*?```", "[code]");
        text = text.replaceAll("`([^`]+)`", "$1");
        text = text.replaceAll("\\*\\*([^*]+)\\*\\*", "$1");
        text = text.replaceAll("__([^_]+)__", "$1");
        text = text.replaceAll("\\*([^*]+)\\*", "$1");
        text = text.replaceAll("_([^_]+)_", "$1");
        text = text.replaceAll("(?m)^#{1,6}\\s*", "");
        text = text.replaceAll("(?m)^\\s*[-*+]\\s+", "- ");
        text = text.replaceAll("(?m)^\\s*\\d+\\.\\s+", "- ");
        text = text.replaceAll("\\s+", " ").trim();
        return text;
    }

    private List<String> wrapText(String text, float maxW) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) { lines.add(""); return lines; }

        StringBuilder line = new StringBuilder();
        StringBuilder word = new StringBuilder();

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ' || isCJK(c)) {
                if (word.length() > 0) {
                    String testLine = line.toString() + word.toString();
                    gl.setText(FontHelper.tipBodyFont, testLine);
                    if (gl.width > maxW && line.length() > 0) {
                        lines.add(line.toString().trim());
                        line.setLength(0);
                    }
                    line.append(word);
                    word.setLength(0);
                }
                if (c == ' ') {
                    line.append(' ');
                } else {
                    String testLine = line.toString() + c;
                    gl.setText(FontHelper.tipBodyFont, testLine);
                    if (gl.width > maxW && line.length() > 0) {
                        lines.add(line.toString().trim());
                        line.setLength(0);
                    }
                    line.append(c);
                }
            } else {
                word.append(c);
            }
        }

        if (word.length() > 0) {
            String testLine = line.toString() + word.toString();
            gl.setText(FontHelper.tipBodyFont, testLine);
            if (gl.width > maxW && line.length() > 0) {
                lines.add(line.toString().trim());
                line.setLength(0);
            }
            line.append(word);
        }
        if (line.length() > 0) lines.add(line.toString().trim());
        if (lines.isEmpty()) lines.add("");
        // Allow up to 50 lines per message (scrollable)
        while (lines.size() > 50) lines.remove(lines.size() - 1);
        return lines;
    }

    private boolean isCJK(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3040 && c <= 0x30FF) ||
               (c >= 0xAC00 && c <= 0xD7AF) || (c >= 0xFF00 && c <= 0xFFEF);
    }

    // Input handling
    private void openCJK() {
        runOnSwingThread(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception e) {
                logger.debug("Failed to apply Swing look and feel", e);
            }

            Window owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
            String r = JOptionPane.showInputDialog(owner, "Enter text (CJK supported):", "Input", JOptionPane.PLAIN_MESSAGE);
            if (r != null && !r.trim().isEmpty()) {
                postToGameThread(() -> input.append(r.trim()));
            }
        });
    }

    private void openSettings() {
        if (settingsDialogOpen) {
            return;
        }
        settingsDialogOpen = true;
        runOnSwingThread(this::showSettingsDialog);
    }

    private void showSettingsDialog() {
        final JDialog[] dialogRef = new JDialog[1];
        try {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception e) {
                logger.debug("Failed to apply Swing look and feel", e);
            }

            AgentConfig config = agent.getConfig();
            JTextField baseUrlField = new JTextField(config.getLlmBaseUrl(), 34);
            JPasswordField apiKeyField = new JPasswordField(config.getLlmApiKey(), 34);
            JComboBox<String> modelBox = new JComboBox<>();
            modelBox.setEditable(true);
            modelBox.setSelectedItem(config.getLlmModel());

            JLabel status = new JLabel(" ");
            JButton fetchButton = new JButton("获取模型");
            JButton saveButton = new JButton("保存");
            JButton cancelButton = new JButton("取消");

            JPanel panel = new JPanel(new GridBagLayout());
            panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            GridBagConstraints gbc = new GridBagConstraints();
            gbc.insets = new Insets(4, 4, 4, 4);
            gbc.fill = GridBagConstraints.HORIZONTAL;
            gbc.gridx = 0;
            gbc.gridy = 0;
            panel.add(new JLabel("Endpoint"), gbc);
            gbc.gridx = 1;
            panel.add(baseUrlField, gbc);
            gbc.gridx = 0;
            gbc.gridy++;
            panel.add(new JLabel("API Key"), gbc);
            gbc.gridx = 1;
            panel.add(apiKeyField, gbc);
            gbc.gridx = 0;
            gbc.gridy++;
            panel.add(new JLabel("Model"), gbc);
            gbc.gridx = 1;
            panel.add(modelBox, gbc);
            gbc.gridx = 1;
            gbc.gridy++;
            JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            buttonRow.add(fetchButton);
            buttonRow.add(saveButton);
            buttonRow.add(cancelButton);
            panel.add(buttonRow, gbc);
            gbc.gridy++;
            panel.add(status, gbc);

            Window owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
            JDialog dialog = new JDialog(owner, "AI 设置", Dialog.ModalityType.APPLICATION_MODAL);
            dialogRef[0] = dialog;
            dialog.setContentPane(panel);
            dialog.setAlwaysOnTop(true);
            dialog.setResizable(false);
            dialog.pack();
            dialog.setLocationRelativeTo(owner);
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

            fetchButton.addActionListener(e -> {
                status.setText("正在获取模型...");
                fetchButton.setEnabled(false);
                String baseUrl = baseUrlField.getText().trim();
                String apiKey = new String(apiKeyField.getPassword()).trim();
                agent.fetchAvailableModels(baseUrl, apiKey).whenComplete((models, error) -> {
                    runOnSwingThread(() -> {
                        fetchButton.setEnabled(true);
                        if (error != null) {
                            status.setText("获取失败: " + formatThrowable(error));
                            return;
                        }
                        modelBox.removeAllItems();
                        if (models != null && !models.isEmpty()) {
                            for (String model : models) {
                                modelBox.addItem(model);
                            }
                            String currentModel = config.getLlmModel();
                            if (currentModel != null && !currentModel.trim().isEmpty()) {
                                modelBox.setSelectedItem(currentModel.trim());
                            } else {
                                modelBox.setSelectedItem(models.get(0));
                            }
                            status.setText("已获取 " + models.size() + " 个模型");
                        } else {
                            modelBox.setSelectedItem(config.getLlmModel());
                            status.setText("未返回模型列表");
                        }
                    });
                });
            });

            saveButton.addActionListener(e -> {
                String baseUrl = baseUrlField.getText().trim();
                String apiKey = new String(apiKeyField.getPassword()).trim();
                Object modelItem = modelBox.getEditor().getItem();
                String model = modelItem != null ? modelItem.toString().trim() : "";
                agent.updateLlmConfig(baseUrl, apiKey, model);
                postToGameThread(() -> addSys("AI设置已保存"));
                dialog.dispose();
            });

            cancelButton.addActionListener(e -> dialog.dispose());

            dialog.setVisible(true);
        } catch (Exception e) {
            logger.error("Failed to open AI settings dialog", e);
            postToGameThread(() -> addSys("AI设置打开失败: " + formatThrowable(e)));
        } finally {
            if (dialogRef[0] != null) {
                dialogRef[0].dispose();
            }
            settingsDialogOpen = false;
        }
    }

    private void runOnSwingThread(Runnable runnable) {
        if (runnable == null) {
            return;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            runnable.run();
        } else {
            SwingUtilities.invokeLater(runnable);
        }
    }

    private void postToGameThread(Runnable runnable) {
        if (runnable == null) {
            return;
        }
        if (Gdx.app != null) {
            Gdx.app.postRunnable(runnable);
        } else {
            runnable.run();
        }
    }

    private String formatThrowable(Throwable throwable) {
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

    private void paste() {
        try {
            String t = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (t != null) input.append(t.replace("\n", " ").replace("\r", ""));
        } catch (Exception ignored) {}
    }

    private void send(String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        if (text.startsWith("/")) {
            String cmd = text.toLowerCase();
            if (cmd.equals("/help") || cmd.equals("/h")) addSys("命令：/analyze 分析 /tip 提示 /clear 清空 /help 帮助");
            else if (cmd.equals("/analyze") || cmd.equals("/a")) analyze();
            else if (cmd.equals("/tip") || cmd.equals("/t")) tip();
            else if (cmd.equals("/clear") || cmd.equals("/c")) clear();
            else addSys("Unknown: " + text);
        } else {
            addUser(text);
            ask(text);
        }
    }

    private void analyze() {
        if (streaming) return;
        addSys("正在分析游戏状态...");
        streaming = true;
        synchronized (streamBuf) { streamBuf.setLength(0); }
        streamingMessageIndex = -1;

        agent.analyze(
            chunk -> { synchronized (streamBuf) { streamBuf.append(chunk); } },
            () -> {
                String r;
                synchronized (streamBuf) { r = streamBuf.toString(); streamBuf.setLength(0); }
                final List<DisplayLine> display = formatForDisplay(r, ResponseKind.AI);
                Gdx.app.postRunnable(() -> {
                    replaceStreamingMessage(display, ResponseKind.AI);
                    streaming = false;
                    scroll = 0;
                });
            }
        );
    }

    private void tip() {
        if (streaming) return;
        addSys("获取战斗提示...");
        agent.getQuickTip().thenAccept(t ->
            Gdx.app.postRunnable(() -> {
                addAI(t);
                scroll = 0;
            })
        );
    }

    private void playAgent() {
        if (streaming || agent.isRunning()) {
            if (agent.isRunning()) {
                agent.stop();
                addSys("正在停止AI...");
            }
            return;
        }
        addSys("AI开始游戏...");
        streaming = true;
        synchronized (streamBuf) { streamBuf.setLength(0); }
        streamingMessageIndex = -1;

        agent.play(
            chunk -> {
                synchronized (streamBuf) { streamBuf.append(chunk); }
            },
            () -> {
                String r;
                synchronized (streamBuf) { r = streamBuf.toString(); streamBuf.setLength(0); }
                Gdx.app.postRunnable(() -> {
                    if (!r.isEmpty()) {
                        replaceStreamingMessage(formatForDisplay(r, ResponseKind.AI), ResponseKind.AI);
                    }
                    addSys("AI完成操作");
                    streaming = false;
                    scroll = 0;
                });
            }
        );
    }

    private void clear() {
        messages.clear();
        agent.clearChatHistory();  // Also clear LLM conversation history
        scroll = 0;
        addSys("聊天已清空");
    }

    private void ask(String q) {
        if (streaming) return;
        streaming = true;
        synchronized (streamBuf) { streamBuf.setLength(0); }
        streamingMessageIndex = -1;

        agent.chat(q,
            chunk -> { synchronized (streamBuf) { streamBuf.append(chunk); } },
            () -> {
                String r;
                synchronized (streamBuf) { r = streamBuf.toString(); streamBuf.setLength(0); }
                final List<DisplayLine> display = formatForDisplay(r, ResponseKind.AI);
                Gdx.app.postRunnable(() -> {
                    replaceStreamingMessage(display, ResponseKind.AI);
                    streaming = false;
                    scroll = 0;
                });
            }
        );
    }

    private void addUser(String t) { addMessage(prefixMessage("You:", t, USER_BG, USER_BORDER, LINE_NEUTRAL, ResponseKind.USER)); }
    private void addAI(String t) { addAI(formatForDisplay(t, ResponseKind.AI)); }
    private void addAI(List<DisplayLine> lines) { addMessage(new Msg("AI:", lines, AI_BG, AI_BORDER)); }
    private void addSys(String t) { addMessage(prefixMessage("", t, SYS_BG, SYS_BORDER, LINE_IMPORTANT, ResponseKind.SYSTEM)); }

    private Msg prefixMessage(String prefix, String text, Color bg, Color border, Color color, ResponseKind kind) {
        List<DisplayLine> lines = splitToLines(prefix, text, color, kind);
        return new Msg(prefix, lines, bg, border);
    }

    private List<DisplayLine> formatForDisplay(String text, ResponseKind kind) {
        if (text == null) {
            return Collections.emptyList();
        }

        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return Collections.emptyList();
        }

        String normalized = summarizeResponse(trimmed);
        List<DisplayLine> lines = splitToLines(kind == ResponseKind.SYSTEM ? "" : "AI:", normalized, defaultColorFor(kind), kind);
        if (lines.size() > MAX_DISPLAY_LINES) {
            List<DisplayLine> clipped = new ArrayList<>(lines.subList(0, MAX_DISPLAY_LINES));
            clipped.add(new DisplayLine("…", LINE_MUTED, kind, Importance.LOW));
            return clipped;
        }
        return lines;
    }

    private String summarizeResponse(String text) {
        if (text.startsWith("{") || text.startsWith("[")) {
            try {
                JsonElement element = new JsonParser().parse(text);
                if (element.isJsonObject()) {
                    return summarizeJson(element.getAsJsonObject());
                }
                if (element.isJsonArray()) {
                    return "列表项数: " + element.getAsJsonArray().size();
                }
            } catch (Exception ignored) {
                // fall through to plain text
            }
        }
        if (isErrorText(text)) {
            return "错误: " + stripErrorPrefix(text);
        }
        return text.length() > MAX_DISPLAY_TEXT_CHARS ? text.substring(0, MAX_DISPLAY_TEXT_CHARS) + "..." : text;
    }

    private String summarizeJson(JsonObject obj) {
        if (obj.has("error")) {
            return "错误: " + safeJsonValue(obj.get("error"));
        }
        if (obj.has("message")) {
            String message = safeJsonValue(obj.get("message"));
            if (obj.has("success") && !obj.get("success").getAsBoolean()) {
                return "失败: " + message;
            }
            return message;
        }
        if (obj.has("screen_type")) {
            StringBuilder sb = new StringBuilder("界面: ").append(safeJsonValue(obj.get("screen_type")));
            if (obj.has("choices") && obj.get("choices").isJsonArray()) {
                sb.append(" | 选项数: ").append(obj.getAsJsonArray("choices").size());
            }
            return sb.toString();
        }
        if (obj.has("data") && obj.get("data").isJsonArray()) {
            return "模型数: " + obj.getAsJsonArray("data").size();
        }
        if (obj.has("choices") && obj.get("choices").isJsonArray()) {
            return "选项数: " + obj.getAsJsonArray("choices").size();
        }
        if (obj.has("result")) {
            JsonElement result = obj.get("result");
            if (result.isJsonObject()) {
                return summarizeJson(result.getAsJsonObject());
            }
            if (result.isJsonArray()) {
                return "结果项数: " + result.getAsJsonArray().size();
            }
            return safeJsonValue(result);
        }
        return obj.toString().length() > MAX_DISPLAY_TEXT_CHARS ? obj.toString().substring(0, MAX_DISPLAY_TEXT_CHARS) + "..." : obj.toString();
    }

    private String safeJsonValue(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        try {
            return element.getAsString();
        } catch (Exception e) {
            return element.toString();
        }
    }

    private List<DisplayLine> splitToLines(String prefix, String text, Color defaultColor, ResponseKind kind) {
        List<DisplayLine> lines = new ArrayList<>();
        String sanitized = normalizeText(text);
        String[] rawLines = sanitized.split("\\n", -1);
        for (String rawLine : rawLines) {
            String line = rawLine == null ? "" : rawLine.trim();
            if (line.isEmpty()) {
                lines.add(new DisplayLine(" ", defaultColor, kind, Importance.LOW));
                continue;
            }
            String full = prefix == null || prefix.isEmpty() ? line : prefix + " " + line;
            List<String> wrapped = wrapText(full, WIDTH - PAD * 5);
            if (wrapped.isEmpty()) {
                wrapped = Collections.singletonList(full);
            }
            for (String item : wrapped) {
                String clean = clampLine(item);
                lines.add(new DisplayLine(clean, colorForLine(clean, defaultColor, kind), kind, importanceForLine(clean)));
            }
        }
        return lines;
    }

    private String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private String clampLine(String line) {
        if (line == null) {
            return "";
        }
        String cleaned = cleanMarkdown(line).trim();
        if (cleaned.length() <= MAX_DISPLAY_LINE_CHARS) {
            return cleaned;
        }
        return cleaned.substring(0, MAX_DISPLAY_LINE_CHARS) + "...";
    }

    private Color defaultColorFor(ResponseKind kind) {
        if (kind == ResponseKind.ERROR) {
            return LINE_ERROR;
        }
        if (kind == ResponseKind.SYSTEM) {
            return LINE_IMPORTANT;
        }
        return LINE_NEUTRAL;
    }

    private Color colorForLine(String line, Color fallback, ResponseKind kind) {
        String lower = line.toLowerCase(Locale.ROOT);
        if (isErrorText(line) || lower.contains("失败") || lower.contains("错误") || lower.contains("error")) {
            return LINE_ERROR;
        }
        if (lower.contains("关键") || lower.contains("优先") || lower.contains("重要") || lower.contains("boss") || lower.contains("精英")) {
            return LINE_IMPORTANT;
        }
        if (lower.contains("完成") || lower.contains("成功") || lower.contains("推荐") || lower.contains("提升") || lower.contains("继续")) {
            return LINE_SUCCESS;
        }
        if (kind == ResponseKind.ERROR) {
            return LINE_ERROR;
        }
        return fallback;
    }

    private Importance importanceForLine(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        if (isErrorText(line) || lower.contains("失败") || lower.contains("错误") || lower.contains("error")) {
            return Importance.HIGH;
        }
        if (lower.contains("关键") || lower.contains("优先") || lower.contains("重要") || lower.contains("boss") || lower.contains("精英")) {
            return Importance.HIGH;
        }
        if (lower.contains("完成") || lower.contains("成功") || lower.contains("推荐") || lower.contains("提升")) {
            return Importance.MEDIUM;
        }
        return Importance.LOW;
    }

    private boolean isErrorText(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        return trimmed.startsWith("Error:")
                || trimmed.startsWith("[Error")
                || trimmed.startsWith("错误:")
                || trimmed.startsWith("失败:")
                || trimmed.contains("LLM API error");
    }

    private String stripErrorPrefix(String text) {
        String cleaned = text == null ? "" : text.trim();
        cleaned = cleaned.replaceFirst("^\\[?Error:?\\]?\\s*", "");
        cleaned = cleaned.replaceFirst("^错误:?\\s*", "");
        cleaned = cleaned.replaceFirst("^失败:?\\s*", "");
        return cleaned;
    }

    private void addMessage(Msg message) {
        if (message == null || message.lines.isEmpty()) {
            return;
        }
        messages.add(message);
        while (messages.size() > MAX_UI_MESSAGES) {
            messages.remove(0);
        }
        scroll = 0;
    }

    private void replaceStreamingMessage(List<DisplayLine> lines, ResponseKind kind) {
        Msg next = new Msg(kind == ResponseKind.ERROR ? "错误:" : "AI:", lines, kind == ResponseKind.ERROR ? AI_BG : AI_BG, kind == ResponseKind.ERROR ? AI_BORDER : AI_BORDER);
        if (streamingMessageIndex >= 0 && streamingMessageIndex < messages.size()) {
            messages.set(streamingMessageIndex, next);
            return;
        }
        messages.add(next);
        streamingMessageIndex = messages.size() - 1;
        while (messages.size() > MAX_UI_MESSAGES) {
            messages.remove(0);
            streamingMessageIndex = Math.max(-1, streamingMessageIndex - 1);
        }
    }

    private List<DisplayLine> expandMessageLines(Msg message, float maxW) {
        List<DisplayLine> result = new ArrayList<>();
        String prefix = message.prefix == null ? "" : message.prefix.trim();
        for (DisplayLine entry : message.lines) {
            String base = entry.text == null ? "" : entry.text;
            String lineText = prefix.isEmpty() ? base : prefix + " " + base;
            List<String> wrapped = wrapText(cleanMarkdown(lineText), maxW);
            if (wrapped.isEmpty()) {
                wrapped = Collections.singletonList("");
            }
            for (String wrappedLine : wrapped) {
                String clean = clampLine(wrappedLine);
                result.add(new DisplayLine(clean, entry.color, entry.kind, entry.importance));
            }
        }
        if (result.isEmpty()) {
            result.add(new DisplayLine("", LINE_NEUTRAL, ResponseKind.SYSTEM, Importance.LOW));
        }
        return result;
    }

    public void triggerAnalysis() {
        if (!visible) show();
        analyze();
    }

    private enum ResponseKind {
        AI,
        SYSTEM,
        ERROR,
        USER
    }

    private enum Importance {
        LOW,
        MEDIUM,
        HIGH
    }

    private static class DisplayLine {
        final String text;
        final Color color;
        final ResponseKind kind;
        final Importance importance;

        DisplayLine(String text, Color color, ResponseKind kind, Importance importance) {
            this.text = text;
            this.color = color;
            this.kind = kind;
            this.importance = importance;
        }
    }

    private static class Msg {
        final String prefix;
        final List<DisplayLine> lines;
        final Color bg;
        final Color border;

        Msg(String prefix, List<DisplayLine> lines, Color bg, Color border) {
            this.prefix = prefix;
            this.lines = lines;
            this.bg = bg;
            this.border = border;
        }
    }
}
