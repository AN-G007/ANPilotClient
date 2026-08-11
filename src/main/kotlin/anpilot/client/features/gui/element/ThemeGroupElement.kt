package anpilot.client.features.gui.element

import anpilot.client.api.gui.ANGuiRenderContext
import anpilot.client.features.gui.component.ANElement
import anpilot.client.features.manager.ANConfigManager
import anpilot.client.features.module.anpilot.ANTheme
import anpilot.client.features.setting.ANSetting
import anpilot.client.features.setting.impl.ThemeGroupSetting
import org.lwjgl.glfw.GLFW
import java.awt.Color

class ThemeGroupElement(
    private val setting: ANSetting<ThemeGroupSetting>
) : ANElement(height = ROW_HEIGHT) {
    private companion object {
        private const val ROWS = 6
        private const val THEME_ROWS = ROWS - 1
        private const val ROW_HEIGHT = 18f
        private const val ROW_GAP = 2f
        private const val PAGE_HEIGHT = 14f
        private const val RADIUS = 5f
        private const val BORDER = 1f
        private const val TEXT_SCALE = 0.62f
        private val ADD_FILL = Color(57, 57, 57, 197)
        private val ADD_BORDER = Color(17, 108, 100, 255)
        private val ADD_ICON_FILL = Color(27, 27, 27, 224)
        private val ADD_ICON = Color(0, 0, 255, 255)
        private val ADD_ICON_HOVER = Color(255, 3, 79, 255)
    }

    private var inputMode = false
    private var inputRow = -1
    private var inputText = ""
    private var page = 0

    override fun render(context: ANGuiRenderContext, mouseX: Int, mouseY: Int, deltaTicks: Float) {
        val themes = ANConfigManager.themeNames()
        val currentName = ANConfigManager.currentThemeName()
        setting.value.setTheme_Name(currentName)
        val pageCount = pageCount(themes.size)
        page = page.coerceIn(0, pageCount - 1)
        val startIndex = page * THEME_ROWS
        val rows = visibleThemeRows(themes.size)

        height = dynamicHeight(themes.size)

        for (row in 0 until rows) {
            val rowY = y + row * (ROW_HEIGHT + ROW_GAP)
            renderThemeRow(context, mouseX, mouseY, rowY, themes[startIndex + row], currentName)
        }

        val addRowY = y + rows * (ROW_HEIGHT + ROW_GAP)
        renderAddRow(context, mouseX, mouseY, rows, addRowY)

        if (pageCount > 1) {
            renderPageControls(context, mouseX, mouseY, addRowY + ROW_HEIGHT + ROW_GAP)
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button != 0 || !isHovered(mouseX, mouseY)) return false
        val themes = ANConfigManager.themeNames()
        page = page.coerceIn(0, pageCount(themes.size) - 1)
        if (handlePageClick(mouseX, mouseY, themes.size)) return true

        val row = ((mouseY - y) / (ROW_HEIGHT + ROW_GAP)).toInt()
        if (row !in 0 until ROWS) return false
        val rowY = y + row * (ROW_HEIGHT + ROW_GAP)
        if (mouseY > rowY + ROW_HEIGHT) return false

        val rows = visibleThemeRows(themes.size)
        if (row < rows) {
            val index = page * THEME_ROWS + row
            if (index !in themes.indices) return false
            ANConfigManager.chooseTheme(themes[index])
            inputMode = false
            inputText = ""
            inputRow = -1
        } else {
            inputMode = true
            inputText = ""
            inputRow = row
        }
        return true
    }

    override fun keyPressed(key: Int, scanCode: Int, modifiers: Int): Boolean {
        if (!inputMode) return false
        when (key) {
            GLFW.GLFW_KEY_ESCAPE -> cancelInput()
            GLFW.GLFW_KEY_ENTER -> {
                ANConfigManager.createTheme(inputText)
                cancelInput()
            }
            GLFW.GLFW_KEY_BACKSPACE -> if (inputText.isNotEmpty()) inputText = inputText.dropLast(1)
            GLFW.GLFW_KEY_DELETE -> inputText = ""
            else -> return false
        }
        return true
    }

    override fun charTyped(chr: Char, modifiers: Int): Boolean {
        if (!inputMode || chr.isISOControl()) return false
        inputText += chr
        return true
    }

    private fun renderThemeRow(context: ANGuiRenderContext, mouseX: Int, mouseY: Int, rowY: Float, name: String, currentName: String) {
        val hovered = mouseX >= x && mouseX <= x + width && mouseY >= rowY && mouseY <= rowY + ROW_HEIGHT
        val selected = name == currentName
        val fill = when {
            selected -> ANTheme.SelOnFill
            hovered -> ANTheme.SelHoverFill
            else -> ANTheme.SelFill
        }
        val border = when {
            selected -> ANTheme.SelOnBorder
            hovered -> ANTheme.SetAccent
            else -> ANTheme.SelBorder
        }
        context.borderedRoundedRect(x, rowY, width, ROW_HEIGHT, RADIUS, BORDER, fill, border)
        context.text(name, x+3, rowY + 5f, ANTheme.SetText.rgb, TEXT_SCALE)
    }

    private fun renderAddRow(context: ANGuiRenderContext, mouseX: Int, mouseY: Int, row: Int, rowY: Float) {
        val rowWidth = width
        val iconSize = 10f
        val iconX = x + rowWidth / 2f - iconSize / 2f
        val iconY = rowY + (ROW_HEIGHT - iconSize) / 2f
        val hovered = mouseX >= iconX && mouseX <= iconX + iconSize && mouseY >= iconY && mouseY <= iconY + iconSize
        val editing = inputMode && inputRow == row
        context.borderedRoundedRect(x, rowY, rowWidth, ROW_HEIGHT, RADIUS, BORDER, ADD_FILL, if (hovered || editing) ANTheme.SelHoverFill else ADD_BORDER)
        if (editing) {
            val text = inputText.ifEmpty { "Theme name" }
            val textWidth = context.textWidth(text, TEXT_SCALE).toFloat()
            context.text(text, x + (rowWidth - textWidth) / 2f, rowY + 6.5f, if (inputText.isEmpty()) Color(180, 180, 180, 180).rgb else ANTheme.SetAccent.rgb, TEXT_SCALE)
            return
        }
        val iconColor = if (hovered) ADD_ICON_HOVER else ADD_ICON
        context.roundedRect(iconX, iconY, iconSize, iconSize, 3f, ADD_ICON_FILL)
        context.roundedRect(iconX + 4f, iconY + 2f, 2f, 6f, 1f, iconColor)
        context.roundedRect(iconX + 2f, iconY + 4f, 6f, 2f, 1f, iconColor)
    }

    private fun dynamicHeight(itemCount: Int): Float {
        val rows = visibleThemeRows(itemCount) + 1
        val listHeight = rows * ROW_HEIGHT + (rows - 1).coerceAtLeast(0) * ROW_GAP
        return if (pageCount(itemCount) > 1) listHeight + ROW_GAP + PAGE_HEIGHT else listHeight
    }

    private fun visibleThemeRows(itemCount: Int): Int {
        return (itemCount - page * THEME_ROWS).coerceIn(0, THEME_ROWS)
    }

    private fun pageCount(itemCount: Int): Int = ((itemCount + THEME_ROWS - 1) / THEME_ROWS).coerceAtLeast(1)

    private fun renderPageControls(context: ANGuiRenderContext, mouseX: Int, mouseY: Int, controlY: Float) {
        val pageCount = pageCount(ANConfigManager.themeNames().size)
        val leftWidth = 15f
        val rightWidth = 15f
        val label = "${page + 1}/$pageCount"
        val labelWidth = context.textWidth(label, TEXT_SCALE).toFloat()
        val leftX = x
        val rightX = x + width - rightWidth
        val labelX = x + (width - labelWidth) / 2f
        val leftHovered = mouseX >= leftX && mouseX <= leftX + leftWidth && mouseY >= controlY && mouseY <= controlY + PAGE_HEIGHT
        val rightHovered = mouseX >= rightX && mouseX <= rightX + rightWidth && mouseY >= controlY && mouseY <= controlY + PAGE_HEIGHT

        context.borderedRoundedRect(leftX, controlY, leftWidth, PAGE_HEIGHT, RADIUS, BORDER, if (leftHovered) ANTheme.SelHoverFill else ANTheme.SelFill, ANTheme.SelBorder)
        context.borderedRoundedRect(rightX, controlY, rightWidth, PAGE_HEIGHT, RADIUS, BORDER, if (rightHovered) ANTheme.SelHoverFill else ANTheme.SelFill, ANTheme.SelBorder)
        context.text("<", leftX + 5f, controlY + 3.5f, ANTheme.SetText.rgb, TEXT_SCALE)
        context.text(">", rightX + 5f, controlY + 3.5f, ANTheme.SetText.rgb, TEXT_SCALE)
        context.text(label, labelX, controlY + 3.5f, ANTheme.SetMutedText.rgb, TEXT_SCALE)
    }

    private fun handlePageClick(mouseX: Double, mouseY: Double, itemCount: Int): Boolean {
        val count = pageCount(itemCount)
        if (count <= 1) return false
        val rows = visibleThemeRows(itemCount) + 1
        val controlY = y + rows * (ROW_HEIGHT + ROW_GAP)
        if (mouseY < controlY || mouseY > controlY + PAGE_HEIGHT) return false
        if (mouseX >= x && mouseX <= x + 28f) {
            page = (page - 1).coerceAtLeast(0)
            return true
        }
        if (mouseX >= x + width - 28f && mouseX <= x + width) {
            page = (page + 1).coerceAtMost(count - 1)
            return true
        }
        return false
    }

    private fun cancelInput() {
        inputMode = false
        inputText = ""
        inputRow = -1
    }
}

