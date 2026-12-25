package snowchat;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * ЛКМ по снегу и тянуть: катится ком и растёт. Отпустить: ставится.
 * Отпустить над снеговиком: ком садится сверху (всего до трёх).
 * ПКМ по снеговику: сломать.
 */
public class SnowChat implements ClientModInitializer {
    private static final int FLAKES = 160;
    private static final float MAX_SNOW = 8f;

    private static final class Flake {
        float x, y, speed, phase;
        int size;
    }

    private static final class Snowman {
        float x;
        final List<Float> balls = new ArrayList<>();
    }

    private final Random random = new Random();
    private final List<Flake> flakes = new ArrayList<>();
    private final List<Snowman> snowmen = new ArrayList<>();
    private float[] snow = new float[0];
    private long lastTime;
    private boolean rolling;
    private float ballX, ballR;

    @Override
    public void onInitializeClient() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof ChatScreen)) return;
            resize(width, height);
            lastTime = System.nanoTime();
            rolling = false;

            ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, delta) -> {
                long now = System.nanoTime();
                float dt = Math.min((now - lastTime) / 1_000_000_000f, 0.05f);
                lastTime = now;
                update(dt, s.width, s.height);
                if (rolling) roll(mouseX, s.width);
                draw(context, s.height);
            });

            ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
                double mouseX = click.x(), mouseY = click.y();
                int button = click.button();
                int ground = s.height - 14;
                if (button == 1) return !destroy(mouseX, mouseY, ground);
                // Только полоса снега над строкой ввода, чтобы клики по тексту работали
                if (button == 0 && mouseY >= ground - 12 && mouseY < ground) {
                    rolling = true;
                    ballX = (float) mouseX;
                    ballR = 2f;
                    return false;
                }
                return true;
            });

            ScreenMouseEvents.afterMouseRelease(screen).register((s, click, consumed) -> {
                if (click.button() == 0) place();
                return consumed;
            });

            ScreenEvents.remove(screen).register(s -> place());
        });
    }

    private void resize(int width, int height) {
        int old = snow.length;
        snow = Arrays.copyOf(snow, width);
        if (width > old) Arrays.fill(snow, old, width, 2f);
        flakes.clear();
        for (int i = 0; i < FLAKES; i++) {
            Flake f = new Flake();
            reset(f, width);
            f.y = random.nextFloat() * (height - 14);
            flakes.add(f);
        }
    }

    private void reset(Flake f, int width) {
        f.x = random.nextFloat() * width;
        f.y = -2;
        f.speed = 18 + random.nextFloat() * 28;
        f.phase = random.nextFloat() * 6.28f;
        f.size = random.nextInt(5) == 0 ? 2 : 1;
    }

    private void update(float dt, int width, int height) {
        for (int i = 0; i < snow.length; i++) {
            snow[i] = Math.min(MAX_SNOW, snow[i] + dt * 0.25f);
        }
        for (Flake f : flakes) {
            f.phase += dt * 2;
            f.x += (float) Math.sin(f.phase) * 8 * dt;
            f.y += f.speed * dt;
            int column = (int) f.x;
            boolean inside = column >= 0 && column < snow.length;
            float level = inside ? snow[column] : 0;
            if (f.y >= height - 14 - level) {
                if (inside) {
                    for (int d = -3; d <= 3; d++) {
                        int c = column + d;
                        if (c >= 0 && c < snow.length) {
                            snow[c] = Math.min(MAX_SNOW, snow[c] + (4 - Math.abs(d)) * 0.12f);
                        }
                    }
                }
                reset(f, width);
            }
        }
    }

    private void roll(float mouseX, int width) {
        float target = Math.max(2, Math.min(width - 3, mouseX));
        float moved = Math.abs(target - ballX);
        ballX = target;
        ballR = Math.min(8f, ballR + moved * 0.04f);
        for (int c = (int) (ballX - ballR); c <= (int) (ballX + ballR); c++) {
            if (moved > 0 && c >= 0 && c < snow.length) snow[c] = Math.max(0.5f, snow[c] - 1.5f);
        }
    }

    private void place() {
        if (!rolling) return;
        rolling = false;
        for (Snowman man : snowmen) {
            if (man.balls.size() < 3 && Math.abs(man.x - ballX) <= man.balls.get(0)) {
                float below = man.balls.get(man.balls.size() - 1);
                man.balls.add(Math.max(2f, Math.min(ballR, below * 0.75f)));
                return;
            }
        }
        Snowman man = new Snowman();
        man.x = ballX;
        man.balls.add(ballR);
        snowmen.add(man);
        if (snowmen.size() > 20) snowmen.remove(0);
    }

    private boolean destroy(double mouseX, double mouseY, int ground) {
        for (int i = snowmen.size() - 1; i >= 0; i--) {
            Snowman man = snowmen.get(i);
            float top = ground;
            for (float r : man.balls) top -= r * 1.7f;
            if (Math.abs(mouseX - man.x) <= man.balls.get(0) && mouseY >= top - 4 && mouseY <= ground) {
                snowmen.remove(i);
                return true;
            }
        }
        return false;
    }

    private void draw(DrawContext context, int height) {
        int ground = height - 14;
        for (int x = 0; x < snow.length; x++) {
            int h = Math.round(snow[x]);
            if (h > 0) context.fill(x, ground - h, x + 1, ground, 0xFFEFF4FA);
        }
        for (Snowman man : snowmen) drawSnowman(context, man, ground);
        if (rolling) circle(context, Math.round(ballX), Math.round(ground - ballR), Math.round(ballR), 0xFFFFFFFF);
        for (Flake f : flakes) {
            int x = (int) f.x, y = (int) f.y;
            context.fill(x, y, x + f.size, y + f.size, 0xCCFFFFFF);
        }
    }

    private void drawSnowman(DrawContext context, Snowman man, int ground) {
        int x = Math.round(man.x);
        float bottom = ground;
        int headY = ground, headR = 0;
        for (float r : man.balls) {
            headR = Math.round(r);
            headY = Math.round(bottom - r);
            circle(context, x, headY, headR + 1, 0xFF9FB4C8);
            circle(context, x, headY, headR, 0xFFFFFFFF);
            bottom -= r * 1.7f;
        }
        if (man.balls.size() < 3) return;
        // глаза, нос-морковка и ведро
        context.fill(x - 2, headY - 2, x - 1, headY - 1, 0xFF202020);
        context.fill(x + 1, headY - 2, x + 2, headY - 1, 0xFF202020);
        context.fill(x, headY, x + 4, headY + 1, 0xFFFF8C1A);
        context.fill(x - headR, headY - headR, x + headR + 1, headY - headR + 1, 0xFF7A4A2A);
        context.fill(x - headR + 1, headY - headR - 4, x + headR, headY - headR, 0xFF9A6036);
    }

    private void circle(DrawContext context, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int half = (int) Math.sqrt(r * r - dy * dy + r * 0.8f);
            context.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }
}
