package anpilot.client.features.gui.element

import anpilot.client.api.gui.ANGuiRenderContext
import anpilot.client.features.gui.component.ANElement
import anpilot.client.features.module.anpilot.ANPilotGuiEditor
import anpilot.client.features.module.anpilot.ANTheme
import anpilot.client.features.setting.ANSetting
import anpilot.client.features.setting.impl.FileSelectSetting

class FileSelectElement(
    private val setting: ANSetting<FileSelectSetting>
) : ANElement(height = COLLAPSED_HEIGHT) {
    private companion object {
        private const val ROWS = 6
        private const val ROW_HEIGHT = 18f
        private const val ROW_GAP = 2f
        private const val COLLAPSED_HEIGHT = 14f
        private const val PAGE_HEIGHT = 14f
        private const val RADIUS = 5f
        private const val BORDER = 1f
        private const val TEXT_SCALE = 0.62f
    }

    private var expanded = false
    private var page = 0

    override fun render(context: ANGuiRenderContext, mouseX: Int, mouseY: Int, deltaTicks: Float) {
        renderBounds(context, mouseX, mouseY)
        val fileSetting = setting.value
        val files = fileSetting.files()
        val pageCount = pageCount(files.size)
        page = page.coerceIn(0, pageCount - 1)
        val current = fileSetting.currentFileName().substringBeforeLast(".").ifEmpty { "NoFiles" }
        val arrow = if (expanded) "v" else ">"

        context.text(setting.name, x, y + 3f, ANTheme.SetText.rgb, 0.68f)
        val label = "$arrow $current"
        val pillWidth = (context.textWidth(label, 0.62f).toFloat() + 10f).coerceAtMost(width)
        context.borderedRoundedRect(x + width - pillWidth, y, pillWidth, 14f, 4f, 1f, ANTheme.SetCtrlFill, ANTheme.SetCtrlBorder)
        context.text(label, x + width - pillWidth + 5f, y + 3f, ANTheme.SetText.rgb, TEXT_SCALE)

        height = if (expanded) COLLAPSED_HEIGHT + ROW_GAP + dynamicListHeight(files.size) else COLLAPSED_HEIGHT
        if (!expanded) return

        val listY = y + COLLAPSED_HEIGHT + ROW_GAP
        val rows = visibleRows(files.size)
        if (files.isEmpty()) {
            context.borderedRoundedRect(x, listY, width, ROW_HEIGHT, RADIUS, BORDER, ANTheme.SelFill, ANTheme.SelBorder)
            context.text("PutFiles ", x + 5f, listY + 6.5f, ANTheme.SetText.rgb, TEXT_SCALE)
            return
        }

        val startIndex = page * ROWS
        for (row in 0 until rows) {
            val rowY = listY + row * (ROW_HEIGHT + ROW_GAP)
            val name = files[startIndex + row]
            val displayName = name.substringBeforeLast(".")
            val hovered = mouseX >= x && mouseX <= x + width && mouseY >= rowY && mouseY <= rowY + ROW_HEIGHT
            val selected = name == fileSetting.fileName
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
            context.text(displayName, x + 5f, rowY + 5f, ANTheme.SetText.rgb, TEXT_SCALE)
        }

        if (pageCount > 1) {
            renderPageControls(context, mouseX, mouseY, listY + rows * (ROW_HEIGHT + ROW_GAP))
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button != 0 || !isHovered(mouseX, mouseY)) return false
        if (mouseY <= y + COLLAPSED_HEIGHT) {
            expanded = !expanded
            return true
        }
        if (!expanded) return false

        val files = setting.value.files()
        page = page.coerceIn(0, pageCount(files.size) - 1)
        if (handlePageClick(mouseX, mouseY, files.size)) return true

        val row = ((mouseY - (y + COLLAPSED_HEIGHT + ROW_GAP)) / (ROW_HEIGHT + ROW_GAP)).toInt()
        if (row in 0 until visibleRows(files.size)) {
            val index = page * ROWS + row
            if (index !in files.indices) return false
            setting.value.setFile(files[index])
            setting.setValue(setting.value)
            (setting.module as? ANPilotGuiEditor)?.syncToTheme()
            expanded = false
            return true
        }
        return false
    }

    private fun visibleRows(itemCount: Int): Int {
        return (itemCount - page * ROWS).coerceIn(0, ROWS)
    }

    private fun dynamicListHeight(itemCount: Int): Float {
        val rows = visibleRows(itemCount).coerceAtLeast(1)
        val listHeight = rows * ROW_HEIGHT + (rows - 1).coerceAtLeast(0) * ROW_GAP
        return if (pageCount(itemCount) > 1) listHeight + ROW_GAP + PAGE_HEIGHT else listHeight
    }

    private fun pageCount(itemCount: Int): Int = ((itemCount + ROWS - 1) / ROWS).coerceAtLeast(1)

    private fun renderPageControls(context: ANGuiRenderContext, mouseX: Int, mouseY: Int, controlY: Float) {
        val pageCount = pageCount(setting.value.files().size)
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
        val rows = visibleRows(itemCount).coerceAtLeast(1)
        val controlY = y + COLLAPSED_HEIGHT + ROW_GAP + rows * (ROW_HEIGHT + ROW_GAP)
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
}

