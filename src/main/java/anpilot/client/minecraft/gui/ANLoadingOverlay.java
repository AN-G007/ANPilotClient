package anpilot.client.minecraft.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

import java.util.Optional;
import java.util.function.Consumer;

public class ANLoadingOverlay extends LoadingOverlay {
    private static final Identifier BACKGROUND_TEXTURE = Identifier.parse("anpilotclient:textures/customimage/anpilotclient2.png");
    private static final Identifier ROCKET_TEXTURE = Identifier.parse("anpilotclient:textures/icons/rocket.png");
    private static final int BACKGROUND_TEXTURE_WIDTH = 2560;
    private static final int BACKGROUND_TEXTURE_HEIGHT = 1440;
    private static final int ROCKET_TEXTURE_WIDTH = 1068;
    private static final int ROCKET_TEXTURE_HEIGHT = 1792;
    private static final int ROCKET_DISPLAY_HEIGHT = 32;
    private static final int ROCKET_DISPLAY_WIDTH = ROCKET_TEXTURE_WIDTH * ROCKET_DISPLAY_HEIGHT / ROCKET_TEXTURE_HEIGHT;
    private static final int BACKGROUND = 0xFF0E1224;
    private static final int BAR_BACKGROUND = 0x665E6A86;
    private static final int BAR_FOREGROUND = 0xFFD8A23A;
    private static final float SMOOTHING = 0.95f;

    private final Minecraft minecraft;
    private final ReloadInstance reload;
    private final Consumer<Optional<Throwable>> onFinish;
    private final boolean fadeIn;

    private float currentProgress;
    private long fadeOutStart = -1L;
    private long fadeInStart = -1L;

    public ANLoadingOverlay(
            Minecraft minecraft,
            ReloadInstance reload,
            Consumer<Optional<Throwable>> onFinish,
            boolean fadeIn
    ) {
        super(minecraft, reload, onFinish, fadeIn);
        this.minecraft = minecraft;
        this.reload = reload;
        this.onFinish = onFinish;
        this.fadeIn = fadeIn;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        int width = context.guiWidth();
        int height = context.guiHeight();
        long now = Util.getMillis();

        if (fadeIn && fadeInStart == -1L) {
            fadeInStart = now;
        }

        float fadeOutProgress = fadeOutStart > -1L ? (float) (now - fadeOutStart) / FADE_OUT_TIME : -1.0f;
        float fadeInProgress = fadeInStart > -1L ? (float) (now - fadeInStart) / FADE_IN_TIME : -1.0f;
        float alpha;

        if (fadeOutProgress >= 1.0f) {
            renderUnderlyingState(context, 0, 0, delta);
            int backgroundAlpha = Mth.ceil((1.0f - Mth.clamp(fadeOutProgress - 1.0f, 0.0f, 1.0f)) * 255.0f);
            context.nextStratum();
            context.fill(0, 0, width, height, withAlpha(BACKGROUND, backgroundAlpha));
            alpha = 1.0f - Mth.clamp(fadeOutProgress - 1.0f, 0.0f, 1.0f);
        } else if (fadeIn) {
            if (fadeInProgress < 1.0f) {
                renderUnderlyingState(context, mouseX, mouseY, delta);
            } else {
                minecraft.gui.hud.extractDeferredSubtitles();
            }

            int backgroundAlpha = Mth.ceil(Mth.clamp((double) fadeInProgress, 0.15D, 1.0D) * 255.0D);
            context.nextStratum();
            context.fill(0, 0, width, height, withAlpha(BACKGROUND, backgroundAlpha));
            alpha = Mth.clamp(fadeInProgress, 0.0f, 1.0f);
        } else {
            ARGB.setVector4fFromARGB32(minecraft.gameRenderer.gameRenderState().guiRenderState.clearColorOverride, BACKGROUND);
            alpha = 1.0f;
        }

        renderFullscreenImage(context, width, height, alpha);
        renderProgress(context, width, height, fadeOutProgress, alpha);

        if (fadeOutProgress >= 2.0f) {
            minecraft.gui.setOverlay(null);
        }
    }

    @Override
    public void tick() {
        if (fadeOutStart == -1L && reload.isDone() && isReadyToFadeOut()) {
            try {
                reload.checkExceptions();
                onFinish.accept(Optional.empty());
            } catch (Throwable throwable) {
                onFinish.accept(Optional.of(throwable));
            }

            fadeOutStart = Util.getMillis();
            Screen screen = minecraft.gui.screen();
            if (screen != null) {
                screen.init(minecraft.getWindow().getGuiScaledWidth(), minecraft.getWindow().getGuiScaledHeight());
            }
        }
    }

    private void renderUnderlyingState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        Screen screen = minecraft.gui.screen();
        if (screen != null) {
            screen.extractRenderStateWithTooltipAndSubtitles(context, mouseX, mouseY, delta);
        } else {
            minecraft.gui.hud.extractDeferredSubtitles();
        }
    }

    private void renderFullscreenImage(GuiGraphicsExtractor context, int width, int height, float alpha) {
        float scale = Math.max(
                (float) width / BACKGROUND_TEXTURE_WIDTH,
                (float) height / BACKGROUND_TEXTURE_HEIGHT
        );
        int drawWidth = Mth.ceil(BACKGROUND_TEXTURE_WIDTH * scale);
        int drawHeight = Mth.ceil(BACKGROUND_TEXTURE_HEIGHT * scale);
        int x = (width - drawWidth) / 2;
        int y = (height - drawHeight) / 2;

        context.enableScissor(0, 0, width, height);
        context.blit(
                RenderPipelines.GUI_TEXTURED,
                BACKGROUND_TEXTURE,
                x,
                y,
                0.0f,
                0.0f,
                drawWidth,
                drawHeight,
                BACKGROUND_TEXTURE_WIDTH,
                BACKGROUND_TEXTURE_HEIGHT,
                BACKGROUND_TEXTURE_WIDTH,
                BACKGROUND_TEXTURE_HEIGHT,
                ARGB.white(alpha)
        );
        context.disableScissor();
    }

    private void renderProgress(GuiGraphicsExtractor context, int width, int height, float fadeOutProgress, float alpha) {
        currentProgress = Mth.clamp(currentProgress * SMOOTHING + reload.getActualProgress() * (1.0f - SMOOTHING), 0.0f, 1.0f);

        if (fadeOutProgress >= 1.0f) {
            return;
        }

        int barWidth = Math.max(180, Math.min(420, (int) (width * 0.55f)));
        int x1 = (width - barWidth) / 2;
        int x2 = x1 + barWidth;
        int y1 = (int) (height * 0.8325D) - 3;
        int y2 = y1 + 6;
        int progressX = x1 + Math.round(barWidth * currentProgress);
        int finalAlpha = Math.round(alpha * (1.0f - Mth.clamp(fadeOutProgress, 0.0f, 1.0f)) * 255.0f);
        int rocketX = x1 + Math.round((barWidth - ROCKET_DISPLAY_WIDTH) * currentProgress);
        int rocketY = y1 - ROCKET_DISPLAY_HEIGHT - 4;

        context.fill(x1, y1, x2, y2, withAlpha(BAR_BACKGROUND, finalAlpha));
        context.fill(x1, y1, progressX, y2, withAlpha(BAR_FOREGROUND, finalAlpha));
        context.blit(
                RenderPipelines.GUI_TEXTURED,
                ROCKET_TEXTURE,
                rocketX,
                rocketY,
                0.0f,
                0.0f,
                ROCKET_DISPLAY_WIDTH,
                ROCKET_DISPLAY_HEIGHT,
                ROCKET_TEXTURE_WIDTH,
                ROCKET_TEXTURE_HEIGHT,
                ROCKET_TEXTURE_WIDTH,
                ROCKET_TEXTURE_HEIGHT,
                ARGB.white(finalAlpha / 255.0f)
        );
    }

    private boolean isReadyToFadeOut() {
        return !fadeIn || fadeInStart > -1L && Util.getMillis() - fadeInStart >= 1000L;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Mth.clamp(alpha, 0, 255) << 24);
    }
}
