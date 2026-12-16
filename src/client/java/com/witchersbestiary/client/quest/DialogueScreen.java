package com.witchersbestiary.client.quest;

import com.witchersbestiary.quest.DialoguePackets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.text.OrderedText;
import org.lwjgl.glfw.GLFW;

public final class DialogueScreen extends Screen {
    private static final int PAPER = 0xffeee5d0;
    private static final int INK = 0xffd8cfba;
    private static final int MUTED = 0xffa99e88;
    private static final int READ = 0xffa3a6a4;
    private static final int BRASS = 0xffc9a468;
    private static final int LINE = 12;

    private record Row(int y, int height, List<OrderedText> lines) {}

    private DialoguePackets.View view;
    private List<OrderedText> speech = List.of();
    private List<Row> rows = List.of();
    private int left, top, panelWidth, panelHeight, contentTop, contentBottom, contentHeight;
    private int scroll, selected = -1;
    private int ticks, waitingSince = -1, presentedPage;
    private ButtonWidget closeButton;
    private boolean silent;
    private boolean portraitColumn;
    private int textRight;

    private DialogueScreen(DialoguePackets.View view) {
        super(view.speaker());
        this.view = view;
    }

    public static void openJournal(net.minecraft.client.MinecraftClient client, Text title, Text objective) {
        var screen = new DialogueScreen(new DialoguePackets.View(UUID.randomUUID(), 1,
                label("journal_title"), title, objective, List.of()));
        screen.silent = true;
        client.setScreen(screen);
    }

    public static void refreshJournal(net.minecraft.client.MinecraftClient client, Text title, Text objective) {
        if (!(client.currentScreen instanceof DialogueScreen screen) || !screen.silent
                || screen.view.title().equals(title) && screen.view.body().equals(objective)) return;
        screen.view = new DialoguePackets.View(screen.session(), screen.view.page(), label("journal_title"),
                title, objective, List.of());
        screen.layout();
    }

    public static void initialize() {
        ClientPlayNetworking.registerGlobalReceiver(DialoguePackets.View.ID, (packet, context) -> {
            var client = context.client();
            if (client.player == null || client.world == null) return;
            if (client.currentScreen instanceof DialogueScreen screen && screen.session().equals(packet.session())) {
                if (packet.page() > screen.view.page()) screen.update(packet);
            } else if (packet.page() == 1 && (client.currentScreen == null || client.currentScreen instanceof DialogueScreen)) {
                client.setScreen(new DialogueScreen(packet));
            } else {
                ClientPlayNetworking.send(new DialoguePackets.Close(packet.session()));
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(DialoguePackets.Close.ID, (packet, context) -> {
            if (context.client().currentScreen instanceof DialogueScreen screen && screen.session().equals(packet.session()))
                screen.dismiss();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (client.currentScreen instanceof DialogueScreen screen) screen.dismiss();
        });
    }

    private UUID session() { return view.session(); }

    @Override
    protected void init() {
        panelWidth = Math.min(440, width - 16);
        panelHeight = Math.min(278, height - 16);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        contentTop = top + 52;
        contentBottom = top + panelHeight - 34;
        closeButton = addDrawableChild(new CloseButton(left + panelWidth - 86, contentBottom + 7));
        layout();
    }

    private void update(DialoguePackets.View next) {
        view = next;
        scroll = 0;
        selected = -1;
        ticks = 0;
        waitingSince = -1;
        layout();
    }

    private void layout() {
        portraitColumn = view.speakerUuid() != null && panelWidth >= 340 && panelHeight >= 195;
        textRight = left + panelWidth - (portraitColumn ? 106 : 0);
        int textWidth = Math.max(16, textRight - left - 52);
        speech = textRenderer.wrapLines(view.body(), textWidth);
        int y = speech.size() * LINE + 12;
        var options = new ArrayList<Row>();
        for (var option : view.options()) {
            var text = option.enabled() ? option.text() : Text.empty().append(option.text()).append("  ·  ")
                    .append(label("locked"));
            String icon = switch (option.style()) {
                case MAIN -> "▶ ";
                case OPTIONAL -> "… ";
                case IMPORTANT_CHOICE -> "◆ ";
                case BACK, EXIT -> "← ";
            };
            var lines = textRenderer.wrapLines(Text.literal(icon).append(text), Math.max(8, textWidth - 12));
            int height = Math.max(23, lines.size() * LINE + 10);
            options.add(new Row(y, height, lines));
            y += height + 5;
        }
        rows = List.copyOf(options);
        contentHeight = y;
        scrollTo(scroll);
    }

    @Override
    public void render(DrawContext draw, int mouseX, int mouseY, float delta) {
        draw.fillGradient(0, 0, width, height, 0x930e1010, 0xc1090a09);
        draw.fill(left - 1, top - 1, left + panelWidth + 1, top + panelHeight + 1, 0xff6f5b40);
        draw.fillGradient(left, top, left + panelWidth, top + panelHeight, 0xff20211e, 0xff141614);
        draw.fill(left + 1, top + 1, left + panelWidth - 1, top + 2, BRASS);
        int titleWidth = textRight - left - (view.speakerUuid() != null && !portraitColumn ? 74 : 34);
        draw.drawText(textRenderer, textRenderer.trimToWidth(view.speaker().getString(), titleWidth), left + 16, top + 12, PAPER, false);
        if (!view.title().getString().isEmpty())
            draw.drawText(textRenderer, textRenderer.trimToWidth(view.title().getString(), titleWidth), left + 16, top + 27, BRASS, false);
        draw.fill(left + 16, top + 43, left + panelWidth - 16, top + 44, 0xff514536);

        renderPortrait(draw);
        draw.enableScissor(left + 14, contentTop, textRight - 14, contentBottom);
        int y = contentTop - scroll;
        for (var line : speech) {
            if (y + LINE > contentTop && y < contentBottom)
                draw.drawText(textRenderer, line, left + 18, y, INK, false);
            y += LINE;
        }
        int hovered = rowAt(mouseX, mouseY);
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            int rowY = contentTop + row.y() - scroll;
            if (rowY >= contentBottom || rowY + row.height() <= contentTop) continue;
            var option = view.options().get(i);
            boolean enabled = option.enabled();
            boolean focused = enabled && (i == selected || i == hovered);
            draw.fill(left + 15, rowY, textRight - 27, rowY + row.height(),
                    focused ? 0xff473a2a : 0xff272822);
            draw.fill(left + 15, rowY, left + 17, rowY + row.height(), focused ? BRASS : 0xff514536);
            int rowText = rowY + 5;
            for (var line : row.lines()) {
                draw.drawText(textRenderer, line, left + 23, rowText, !enabled ? MUTED : switch (option.style()) {
                    case MAIN -> 0xffffce72;
                    case OPTIONAL -> option.read() ? READ : PAPER;
                    default -> PAPER;
                }, false);
                rowText += LINE;
            }
        }
        draw.disableScissor();

        int viewport = viewport();
        if (maxScroll() > 0) {
            int thumb = Math.max(8, (int) ((long) viewport * viewport / contentHeight));
            int handle = contentTop + (viewport - thumb) * scroll / maxScroll();
            draw.fill(textRight - 21, contentTop, textRight - 19, contentBottom, 0xff514536);
            draw.fill(textRight - 22, handle, left + panelWidth - 18, handle + thumb, BRASS);
        }
        draw.fill(left + 15, contentBottom + 2, left + panelWidth - 15, contentBottom + 3, 0xff514536);
        super.render(draw, mouseX, mouseY, delta);
        if (!silent && presentedPage != view.page() && ClientPlayNetworking.canSend(DialoguePackets.Presented.ID)) {
            presentedPage = view.page();
            ClientPlayNetworking.send(new DialoguePackets.Presented(view.session(), presentedPage));
        }
    }

    private void renderPortrait(DrawContext draw) {
        if (view.speakerUuid() == null || client == null || client.world == null
                || !(client.world.getEntityById(view.speakerEntity()) instanceof net.minecraft.entity.LivingEntity speaker)
                || !speaker.isAlive() || !speaker.getUuid().equals(view.speakerUuid())) return;
        int right = left + panelWidth - 16;
        int x = portraitColumn ? textRight - 7 : right - 35;
        int y = portraitColumn ? top + 54 : top + 6;
        int bottom = portraitColumn ? contentBottom - 5 : top + 42;
        draw.fill(x - 1, y - 1, right + 1, bottom + 1, 0xff514536);
        draw.fillGradient(x, y, right, bottom, 0xff282821, 0xff181914);
        int scale = Math.min((right - x) - 8, (int) ((bottom - y - 4) / Math.max(1.0, speaker.getHeight())));
        net.minecraft.client.gui.screen.ingame.InventoryScreen.drawEntity(draw, x, y, right, bottom,
                scale, 0f, (x + right) * 0.5f - 10, (y + bottom) * 0.5f, speaker);
    }

    @Override
    public void renderBackground(DrawContext draw, int mouseX, int mouseY, float delta) {
        // This screen draws its own world scrim. Vanilla's blur would also blur the dialogue text.
    }

    private final class CloseButton extends ButtonWidget {
        CloseButton(int x, int y) {
            super(x, y, 72, 20, label("close"), button -> DialogueScreen.this.close(), DEFAULT_NARRATION_SUPPLIER);
        }

        @Override
        protected void renderWidget(DrawContext draw, int mouseX, int mouseY, float delta) {
            int x = getX();
            int y = getY();
            boolean highlighted = isHovered() || isFocused();
            draw.fill(x, y, x + getWidth(), y + getHeight(), highlighted ? BRASS : 0xff66553d);
            draw.fill(x + 1, y + 1, x + getWidth() - 1, y + getHeight() - 1, highlighted ? 0xff473a2a : 0xff282820);
            draw.drawCenteredTextWithShadow(textRenderer, getMessage(), x + getWidth() / 2, y + 6, PAPER);
        }
    }

    private int rowAt(double x, double y) {
        if (x < left + 15 || x >= textRight - 27 || y < contentTop || y >= contentBottom) return -1;
        double offset = y - contentTop + scroll;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            if (offset >= row.y() && offset < row.y() + row.height()) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (x < left || x > left + panelWidth || y < top || y > top + panelHeight || vertical == 0) return false;
        scrollTo(scroll - (int) Math.round(vertical * LINE * 3));
        return true;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int row = rowAt(x, y);
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && row >= 0) {
            if (view.options().get(row).enabled()) {
                selected = row;
                submit();
            }
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        switch (key) {
            case GLFW.GLFW_KEY_TAB -> {
                int step = hasShiftDown() ? -1 : 1;
                moveFocus(step, true);
                return true;
            }
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN -> {
                int step = key == GLFW.GLFW_KEY_UP ? -1 : 1;
                if (!moveFocus(step, false)) scrollTo(scroll + step * LINE);
                return true;
            }
            case GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_KEY_PAGE_DOWN -> {
                scrollTo(scroll + (key == GLFW.GLFW_KEY_PAGE_UP ? -viewport() : viewport()));
                return true;
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> {
                if (selected >= 0) {
                    submit();
                    return true;
                }
            }
            default -> { }
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private boolean moveFocus(int step, boolean tab) {
        int start = selected;
        if (start < 0 && step < 0) start = rows.size();
        for (int i = start + step; i >= 0 && i < rows.size(); i += step) {
            if (!view.options().get(i).enabled()) continue;
            selected = i;
            setFocused(null);
            var row = rows.get(i);
            if (row.y() < scroll || row.height() > viewport()) scrollTo(row.y());
            else if (row.y() + row.height() > scroll + viewport()) scrollTo(row.y() + row.height() - viewport());
            return true;
        }
        if (tab) {
            selected = -1;
            setFocused(closeButton);
        }
        return false;
    }

    private int viewport() { return Math.max(1, contentBottom - contentTop); }
    private int maxScroll() { return Math.max(0, contentHeight - viewport()); }
    private void scrollTo(int offset) { scroll = Math.clamp(offset, 0, maxScroll()); }

    private void submit() {
        if (waitingSince >= 0 || !ClientPlayNetworking.canSend(DialoguePackets.Reply.ID)) return;
        waitingSince = ticks;
        ClientPlayNetworking.send(new DialoguePackets.Reply(session(), view.page(), selected));
    }

    @Override
    public void tick() {
        ticks++;
        if (client == null || client.player == null || client.world == null || !client.player.isAlive()
                || (waitingSince >= 0 && ticks - waitingSince > 100) || ticks > 1900) close();
    }

    private void dismiss() {
        silent = true;
        close();
    }

    @Override
    public void removed() {
        if (!silent && ClientPlayNetworking.canSend(DialoguePackets.Close.ID))
            ClientPlayNetworking.send(new DialoguePackets.Close(session()));
    }

    @Override public boolean shouldPause() { return false; }

    private static Text label(String key) { return Text.translatable("quest.witchersbestiary." + key); }
}
