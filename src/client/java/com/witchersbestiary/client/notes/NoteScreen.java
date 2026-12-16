package com.witchersbestiary.client.notes;

import com.witchersbestiary.notes.NoteContent;
import com.witchersbestiary.notes.NoteHandler;
import com.witchersbestiary.notes.NotePackets;
import com.witchersbestiary.notes.NoteStyle;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreens;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class NoteScreen extends HandledScreen<NoteHandler> {
    private static final Identifier[] PAPERS = {
            Identifier.of("witchersbestiary:textures/gui/torn_page.png"),
            Identifier.of("witchersbestiary:textures/gui/note_sealed.png"),
            Identifier.of("witchersbestiary:textures/gui/note_torn.png"),
            Identifier.of("witchersbestiary:textures/gui/note_alchemist.png")
    };
    static final int INK = 0xff382013;
    private static final int RULE = 0xff946342;
    private final List<String> pages;
    private String noteTitle;
    private int page;
    private boolean finished, pending, dirty, confirming, closeAfterSave;
    private NoteStyle style;
    private boolean choosingAppearance;
    private final List<ClickableWidget> documentControls = new ArrayList<>();
    private final List<ClickableWidget> appearanceControls = new ArrayList<>();
    private Element previousFocus;
    private int pickerHeight;
    private Text status = Text.empty();

    public NoteScreen(NoteHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        NoteContent content = handler.opening().content();
        pages = new ArrayList<>(content.pages());
        noteTitle = content.title();
        finished = content.finished();
        style = content.style();
    }

    public static void initialize() {
        HandledScreens.register(NoteHandler.TYPE, NoteScreen::new);
        ClientPlayNetworking.registerGlobalReceiver(NotePackets.Result.ID, (result, context) ->
                context.client().execute(() -> {
                    if (context.client().currentScreen instanceof NoteScreen screen
                            && screen.handler.opening().session().equals(result.session())) screen.onResult(result);
                }));
    }

    @Override protected void init() {
        backgroundWidth = Math.min(width - 8, 336);
        backgroundHeight = Math.min(height - 8, 236);
        super.init();
        documentControls.clear();
        appearanceControls.clear();
        previousFocus = null;

        button(x + backgroundWidth - 34, y + 12, 20, Text.literal("×"), () -> close(), !pending, 0xffb68056);
        int contentWidth = backgroundWidth - 44;
        if (confirming) {
            int middle = x + backgroundWidth / 2;
            button(middle - 104, y + backgroundHeight - 55, 98, label("cancel"),
                    () -> { confirming = false; rebuild(); }, true, 0xffbf996a);
            button(middle + 6, y + backgroundHeight - 55, 98, label("finish"),
                    () -> submit(true, false), true, 0xff87563d);
            return;
        }
        if (!finished) {
            var titleBox = new TextFieldWidget(textRenderer, x + 24, y + 51, contentWidth - 4, 12, label("title"));
            titleBox.setMaxLength(NoteContent.MAX_TITLE);
            titleBox.setTextPredicate(value -> NoteContent.valid(value, List.of("")));
            titleBox.setDrawsBackground(false);
            titleBox.setEditableColor(INK);
            titleBox.setPlaceholder(label("title"));
            titleBox.setText(noteTitle);
            titleBox.setChangedListener(value -> { noteTitle = value; dirty = true; status = Text.empty(); });
            titleBox.active = !pending;
            addDrawableChild(titleBox);
        }

        var field = new NoteTextArea(textRenderer, x + 20, y + 72, contentWidth,
                backgroundHeight - 139, pages.get(page), !finished && !pending, label("body"),
                value -> { pages.set(page, value); dirty = true; status = Text.empty(); });
        addDrawableChild(field);
        int middle = x + backgroundWidth / 2;
        int navY = y + backgroundHeight - 63;
        button(middle - 61, navY, 22, Text.literal("‹"), () -> switchPage(page - 1), page > 0 && !pending, 0xffbf996a);
        button(middle + 39, navY, 22, Text.literal("›"), () -> switchPage(page + 1), page + 1 < pages.size() && !pending, 0xffbf996a);
        if (!finished) {
            int gap = 4;
            int itemWidth = (contentWidth - gap * 3) / 4;
            int start = x + 22;
            int actionsY = y + backgroundHeight - 34;
            button(start, actionsY, itemWidth, label("add"), () -> {
                pages.add(page + 1, ""); dirty = true; switchPage(page + 1);
            }, !pending && pages.size() < NoteContent.MAX_PAGES, 0xffbf996a);
            button(start + itemWidth + gap, actionsY, itemWidth, label("remove"), () -> {
                pages.remove(page); dirty = true; switchPage(Math.min(page, pages.size() - 1));
            }, !pending && pages.size() > 1, 0xffbf996a);
            button(start + 2 * (itemWidth + gap), actionsY, itemWidth, label("save"),
                    () -> submit(false, false), !pending, 0xff849073);
            button(start + 3 * (itemWidth + gap), actionsY, itemWidth, label("finish"),
                    () -> { confirming = true; rebuild(); }, !pending, 0xff87563d);
            if (!pending) initAppearancePicker();
        }
    }

    private void initAppearancePicker() {
        Text appearance = label("appearance");
        int buttonWidth = Math.max(86, textRenderer.getWidth(appearance) + 12);
        button(x + backgroundWidth - 40 - buttonWidth, y + 12, buttonWidth, appearance,
                () -> setAppearanceOpen(true), true, 0xffbf996a);
        for (var child : children()) if (child instanceof ClickableWidget widget) documentControls.add(widget);

        int left = x + 23;
        int cardWidth = (backgroundWidth - 54) / 2;
        int cardHeight = Math.min(62, Math.max(27, (backgroundHeight - 78) / 2));
        pickerHeight = cardHeight * 2 + 34;
        for (NoteStyle option : NoteStyle.values()) {
            int i = option.id();
            addAppearance(new AppearanceOption(left + (i % 2) * (cardWidth + 8),
                    y + 55 + (i / 2) * (cardHeight + 5), cardWidth, cardHeight, option));
        }
        addAppearance(new NoteButton(x + backgroundWidth - 47, y + 34, 22, Text.literal("×"),
                ignored -> setAppearanceOpen(false), 0xffbf996a));
        updateAppearanceControls();
    }

    private void addAppearance(ClickableWidget widget) {
        appearanceControls.add(addDrawableChild(widget));
    }

    private void setAppearanceOpen(boolean open) {
        if (open) previousFocus = getFocused();
        choosingAppearance = open;
        updateAppearanceControls();
        setFocused(open ? appearanceControls.get(style.id()) : previousFocus);
    }

    private void updateAppearanceControls() {
        for (var widget : documentControls) widget.visible = !choosingAppearance;
        for (var widget : appearanceControls) widget.visible = choosingAppearance;
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        boolean wasChoosing = choosingAppearance;
        boolean result = super.mouseClicked(mouseX, mouseY, button);
        if (wasChoosing != choosingAppearance)
            setFocused(choosingAppearance ? appearanceControls.get(style.id()) : previousFocus);
        return result || wasChoosing;
    }

    private void button(int bx, int by, int size, Text caption, Runnable action, boolean enabled, int color) {
        var button = new NoteButton(bx, by, size, caption, ignored -> action.run(), color);
        button.active = enabled;
        addDrawableChild(button);
    }

    private void switchPage(int next) {
        page = next;
        rebuild();
    }

    private void rebuild() {
        setFocused(null);
        clearChildren();
        init();
    }

    private void submit(boolean finish, boolean closeAfter) {
        if (pending || finished) return;
        if (!ClientPlayNetworking.canSend(NotePackets.Save.ID) || !NoteContent.valid(noteTitle, pages)) {
            confirming = false;
            status = label("rejected");
            rebuild();
            return;
        }
        confirming = false;
        pending = true;
        closeAfterSave = closeAfter;
        status = label("saving");
        rebuild();
        ClientPlayNetworking.send(new NotePackets.Save(handler.syncId, handler.opening().session(),
                noteTitle, List.copyOf(pages), finish, style));
    }

    private void onResult(NotePackets.Result result) {
        if (!pending) return;
        pending = false;
        if (result.accepted()) {
            dirty = false;
            noteTitle = noteTitle.strip();
            finished = result.finished();
            status = finished ? Text.empty() : label("saved");
            if (closeAfterSave) {
                super.close();
                return;
            }
        } else {
            status = label("rejected");
            closeAfterSave = false;
        }
        rebuild();
    }

    @Override public void close() {
        if (pending) return;
        if (choosingAppearance) { setAppearanceOpen(false); return; }
        if (confirming) { confirming = false; rebuild(); return; }
        if (!finished && dirty && !status.equals(label("rejected"))) submit(false, true);
        else super.close();
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) { close(); return true; }
        if (choosingAppearance) return super.keyPressed(key, scanCode, modifiers);
        var focus = getFocused();
        if (key != GLFW.GLFW_KEY_TAB && (focus instanceof TextFieldWidget || focus instanceof NoteTextArea))
            return focus.keyPressed(key, scanCode, modifiers);
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
        context.drawTexture(PAPERS[style.id()], x, y, backgroundWidth, backgroundHeight, 0, 0, 256, 192, 256, 192);
        context.drawItem(new net.minecraft.item.ItemStack(com.witchersbestiary.registry.ModItems.TORN_PAGE), x + 15, y + 12);
        context.fill(x + 34, y + 32, x + backgroundWidth - 40, y + 33, RULE);

        if (choosingAppearance) {
            context.fill(x + 15, y + 33, x + backgroundWidth - 15, y + 33 + pickerHeight, 0xff67432e);
            context.fill(x + 16, y + 34, x + backgroundWidth - 16, y + 32 + pickerHeight, 0xffeed5a4);
            drawCentered(context, label("appearance"), y + 40);
            return;
        }

        if (confirming) {
            context.drawCenteredTextWithShadow(textRenderer, label("confirm_title"),
                    x + backgroundWidth / 2, y + 71, 0xff5b3020);
            context.drawTextWrapped(textRenderer, label("confirm_body"), x + 35, y + 96, backgroundWidth - 70, INK);
            return;
        }

        context.fill(x + 18, y + 69, x + backgroundWidth - 20, y + backgroundHeight - 65, 0x26ffefd2);
        if (!finished) {
            context.fill(x + 19, y + 47, x + backgroundWidth - 21, y + 64, 0x6bfff2cc);
            context.fill(x + 19, y + 63, x + backgroundWidth - 21, y + 64, RULE);
        }
        drawCentered(context, Text.literal((page + 1) + " / " + pages.size()), y + backgroundHeight - 58);
        if (!status.getString().isEmpty()) drawCentered(context, status, y + backgroundHeight - 43);
    }

    private void drawCentered(DrawContext context, Text text, int top) {
        context.drawText(textRenderer, text, x + (backgroundWidth - textRenderer.getWidth(text)) / 2, top, INK, false);
    }

    @Override protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
        context.drawText(textRenderer, title, 35, 16, INK, false);
        if (confirming || choosingAppearance) return;
        Text state = label(finished ? "finished" : "draft");
        context.drawText(textRenderer, state, backgroundWidth - 24 - textRenderer.getWidth(state), 36, 0xff7e3d2b, false);
        if (finished) {
            String name = noteTitle.isBlank() ? title.getString() : noteTitle;
            context.drawText(textRenderer, textRenderer.trimToWidth(name, backgroundWidth - 48), 23, 52, INK, false);
        }
    }

    private static Text label(String path) { return Text.translatable("screen.witchersbestiary.note." + path); }

    private final class AppearanceOption extends ButtonWidget {
        private final NoteStyle option;

        AppearanceOption(int x, int y, int width, int height, NoteStyle option) {
            super(x, y, width, height, label("style." + option.key()), ignored -> {
                if (style != option) { style = option; dirty = true; status = Text.empty(); }
                setAppearanceOpen(false);
            }, DEFAULT_NARRATION_SUPPLIER);
            this.option = option;
        }

        @Override protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
            int left = getX(), top = getY();
            boolean selected = style == option;
            int frame = isFocused() || isHovered() ? 0xff825529 : selected ? 0xff5c673c : 0xffb1875c;
            context.fill(left, top, left + width, top + height, frame);
            context.fill(left + 2, top + 2, left + width - 2, top + height - 2, selected ? 0xffffe6b3 : 0xffe8cca0);
            int previewHeight = height - 17, previewWidth = Math.min(width - 12, previewHeight * 4 / 3);
            int previewX = left + (width - previewWidth) / 2;
            context.fill(previewX, top + 2, previewX + previewWidth, top + 2 + previewHeight, 0xff703f28);
            context.drawTexture(PAPERS[option.id()], previewX, top + 2, previewWidth, previewHeight, 0, 0, 256, 192, 256, 192);
            String caption = textRenderer.trimToWidth(getMessage().getString(), width - 10);
            context.drawText(textRenderer, caption, left + (width - textRenderer.getWidth(caption)) / 2,
                    top + height - 12, INK, false);
            if (selected) context.drawText(textRenderer, "✓", left + 5, top + 5, 0xff45582f, false);
        }
    }

    private class NoteButton extends ButtonWidget {
        private final int color;

        NoteButton(int x, int y, int width, Text label, PressAction action, int color) {
            super(x, y, width, 18, label, action, DEFAULT_NARRATION_SUPPLIER);
            this.color = color;
        }

        @Override protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
            int left = getX(), top = getY();
            context.fill(left, top, left + width, top + height, 0xff6e412b);
            context.fill(left + 1, top + 1, left + width - 1, top + height - 2,
                    !active ? 0xffc7a97a : isHovered() || isFocused() ? 0xffe0ba83 : color);
            int ink = active && color == 0xff87563d && !isHovered() && !isFocused() ? 0xffffebca : INK;
            context.drawText(textRenderer, getMessage(), left + (width - textRenderer.getWidth(getMessage())) / 2,
                    top + 5, ink, false);
        }
    }
}
