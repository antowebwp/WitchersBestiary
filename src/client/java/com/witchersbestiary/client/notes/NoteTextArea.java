package com.witchersbestiary.client.notes;

import com.witchersbestiary.notes.NoteContent;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.EditBox;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.ScrollableWidget;
import net.minecraft.text.Text;

/** The vanilla multiline text engine on a parchment-colored surface. */
final class NoteTextArea extends ScrollableWidget {
    private static final int LINE_HEIGHT = 11;
    private final TextRenderer font;
    private final PaperEditBox model;
    private final boolean editable;

    NoteTextArea(TextRenderer font, int x, int y, int width, int height, String text, boolean editable,
                 Text label, Consumer<String> change) {
        super(x, y, width, height, label);
        this.font = font;
        this.editable = editable;
        model = new PaperEditBox(font, width - getPaddingDoubled() - 3);
        model.setMaxLength(NoteContent.MAX_PAGE);
        model.setText(text);
        model.setChangeListener(value -> {
            String clean = NoteContent.cleanPageInput(value);
            if (!clean.equals(value)) model.setText(clean);
            else change.accept(value);
        });
        model.setCursorChangeListener(() -> {
            int row = model.getCurrentLineIndex() * LINE_HEIGHT;
            if (row < getScrollY()) setScrollY(row);
            else if (row + LINE_HEIGHT > getScrollY() + height - getPaddingDoubled())
                setScrollY(row + LINE_HEIGHT - height + getPaddingDoubled());
        });
    }

    @Override protected int getContentsHeight() { return model.getLineCount() * LINE_HEIGHT; }
    @Override protected double getDeltaYPerScroll() { return LINE_HEIGHT * 2; }
    @Override protected void drawBox(DrawContext context) {
        int border = isFocused() ? 0xff805335 : 0x80805335;
        context.drawBorder(getX(), getY(), width, height, border);
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!super.mouseClicked(mouseX, mouseY, button)) return false;
        if (editable && isWithinBounds(mouseX, mouseY)) moveCursor(mouseX, mouseY, Screen.hasShiftDown());
        return true;
    }

    @Override public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (super.mouseDragged(mouseX, mouseY, button, dx, dy)) return true;
        if (!editable || !isFocused() || button != 0) return false;
        moveCursor(mouseX, mouseY, true);
        return true;
    }

    private void moveCursor(double mouseX, double mouseY, boolean selecting) {
        double row = (mouseY - getY() - getPadding() + getScrollY()) / LINE_HEIGHT;
        model.setSelecting(selecting);
        model.moveCursor(mouseX - getX() - getPadding(), Math.max(0, Math.floor(row)) * 9 + 1);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        return editable && isFocused() && model.handleSpecialKey(key) || super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean charTyped(char chr, int modifiers) {
        if (!editable || !isFocused() || !NoteContent.valid("", List.of(String.valueOf(chr)))) return false;
        model.setSelecting(false);
        model.replaceSelection(String.valueOf(chr));
        return true;
    }

    @Override protected void renderContents(DrawContext context, int mouseX, int mouseY, float delta) {
        int left = getX() + getPadding(), top = getY() + getPadding();
        String raw = model.getText();
        var selection = model.selectionRange();
        int cursorLine = model.getCurrentLineIndex();
        for (int row = 0; row < model.getLineCount(); row++) {
            Range line = model.lineRange(row);
            int begin = line.begin(), end = line.end();
            int y = top + row * LINE_HEIGHT;
            if (editable && isFocused() && model.hasSelection()) {
                int from = Math.max(begin, selection.begin()), to = Math.min(end, selection.end());
                if (from < to) context.fill(left + font.getWidth(raw.substring(begin, from)), y - 1,
                        left + font.getWidth(raw.substring(begin, to)), y + 9, 0x609b6827);
            }
            context.drawText(font, raw.substring(begin, end), left, y, NoteScreen.INK, false);
            if (editable && isFocused() && row == cursorLine && net.minecraft.util.Util.getMeasuringTimeMs() / 500 % 2 == 0) {
                int cursor = Math.min(end, Math.max(begin, model.getCursor()));
                int cx = left + font.getWidth(raw.substring(begin, cursor));
                context.fill(cx, y - 1, cx + 1, y + 9, NoteScreen.INK);
            }

        }
    }

    private record Range(int begin, int end) { }

    private static final class PaperEditBox extends EditBox {
        PaperEditBox(TextRenderer font, int width) { super(font, width); }

        Range selectionRange() {
            var selection = getSelection();
            return new Range(selection.beginIndex(), selection.endIndex());
        }

        Range lineRange(int index) {
            var line = getLine(index);
            return new Range(line.beginIndex(), line.endIndex());
        }
    }

    @Override protected void appendClickableNarrations(NarrationMessageBuilder builder) {
        appendDefaultNarrations(builder);
    }
}
