package snowchat;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * ЛКМ по снегу: набрать ком. Тянуть по снегу: катать. Поднять и отпустить: бросить.
 * ЛКМ по кому: поднять его. ПКМ по кому: рассыпать.
 *
 * Всё считается в мелких пикселях: k штук на один пиксель интерфейса.
 */
public class SnowChat implements ClientModInitializer {
    private static final int FLAKES = 320;
    private static final int MAX_BALLS = 30;

    private static final class Flake {
        float x, y, speed, phase, depth;
    }

    private static final class Ball {
        float x, y, vx, vy, r;
        Ball support;
    }

    private static final class Crumb {
        float x, y, vx, vy, amount;
        int size;
    }

    private final Random random = new Random();
    private final List<Flake> flakes = new ArrayList<>();
    private final List<Ball> balls = new ArrayList<>();
    private final List<Crumb> crumbs = new ArrayList<>();
    private float[] snow = new float[0];
    private int k = 0;
    private int width, ground;
    private long lastTime;
    private Ball held;

    @Override
    public void onInitializeClient() {
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof ChatScreen)) return;
            resize(w, h);
            lastTime = System.nanoTime();

            ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, delta) -> {
                long now = System.nanoTime();
                float dt = Math.min((now - lastTime) / 1_000_000_000f, 0.05f);
                lastTime = now;
                if (dt > 0) update(dt, mouseX * k, mouseY * k);
                draw(context);
            });

            ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
                float x = (float) click.x() * k, y = (float) click.y() * k;
                Ball hit = ballAt(x, y);
                if (click.button() == 1 && hit != null) {
                    crumble(hit);
                    return false;
                }
                if (click.button() != 0) return true;
                if (hit == null && y < ground && y >= ground - 16 * k) hit = scoop(x);
                if (hit == null) return true; // обычный клик по чату
                held = hit;
                held.support = null;
                return false;
            });

            ScreenMouseEvents.afterMouseRelease(screen).register((s, click, consumed) -> {
                if (click.button() == 0) held = null;
                return consumed;
            });

            ScreenEvents.remove(screen).register(s -> held = null);
        });
    }

    private void resize(int guiWidth, int guiHeight) {
        int scale = Math.max(1, (int) MinecraftClient.getInstance().getWindow().getScaleFactor());
        if (scale != k) {
            k = scale;
            snow = new float[0];
            balls.clear();
        }
        width = guiWidth * k;
        ground = (guiHeight - 14) * k;
        held = null;
        crumbs.clear();
        int old = snow.length;
        snow = Arrays.copyOf(snow, width);
        for (int i = old; i < width; i++) {
            snow[i] = k * (3f + (float) Math.sin(i * 0.021 / k * 3) + (float) Math.sin(i * 0.057 / k * 3) * 0.6f);
        }
        flakes.clear();
        for (int i = 0; i < FLAKES; i++) {
            Flake f = new Flake();
            reset(f);
            f.y = random.nextFloat() * ground;
            flakes.add(f);
        }
    }

    private void reset(Flake f) {
        f.x = random.nextFloat() * width;
        f.y = -3;
        f.depth = random.nextFloat();
        f.speed = (12 + f.depth * 32) * k;
        f.phase = random.nextFloat() * 6.28f;
    }

    /** Добавляет (или убирает) снег горкой вокруг точки. amount в квадратных пикселях. */
    private void addSnow(float x, float amount, int spread) {
        int center = (int) x;
        float total = (spread + 1) * (spread + 1);
        for (int d = -spread; d <= spread; d++) {
            int c = center + d;
            if (c >= 0 && c < width) {
                snow[c] = Math.min(13f * k, snow[c] + amount * (spread + 1 - Math.abs(d)) / total);
            }
        }
    }

    /** Забирает долю снега из столбиков и возвращает, сколько набралось. */
    private float take(float from, float to, float share) {
        float got = 0;
        for (int c = Math.max(0, (int) from); c < Math.min(width, (int) to); c++) {
            float part = Math.max(0, snow[c] - 0.5f * k) * share;
            snow[c] -= part;
            got += part;
        }
        return got;
    }

    private Ball scoop(float x) {
        float area = take(x - 6 * k, x + 6 * k, 0.8f);
        float r = (float) Math.sqrt(area / Math.PI);
        if (r < 1.5f * k) { // снега слишком мало
            addSnow(x, area, 4 * k);
            return null;
        }
        Ball ball = new Ball();
        ball.x = x;
        ball.r = r;
        ball.y = ground - r;
        balls.add(ball);
        if (balls.size() > MAX_BALLS) balls.remove(0);
        return ball;
    }

    private Ball ballAt(float x, float y) {
        for (int i = balls.size() - 1; i >= 0; i--) {
            Ball b = balls.get(i);
            float dx = x - b.x, dy = y - b.y, reach = b.r + k;
            if (dx * dx + dy * dy <= reach * reach) return b;
        }
        return null;
    }

    private void crumble(Ball ball) {
        balls.remove(ball);
        if (held == ball) held = null;
        float area = (float) Math.PI * ball.r * ball.r;
        int count = Math.max(12, Math.min(140, (int) (area / (k * k * 1.5f))));
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            float dist = (float) Math.sqrt(random.nextDouble()) * ball.r;
            Crumb c = new Crumb();
            c.x = ball.x + (float) Math.cos(angle) * dist;
            c.y = ball.y + (float) Math.sin(angle) * dist;
            c.vx = (float) Math.cos(angle) * (10 + random.nextFloat() * 45) * k;
            c.vy = ((float) Math.sin(angle) * 40 - 35) * k;
            c.size = 1 + random.nextInt(k + 1);
            c.amount = area / count;
            crumbs.add(c);
        }
    }

    private void update(float dt, float mouseX, float mouseY) {
        // снегопад
        for (Flake f : flakes) {
            f.phase += dt * (1 + f.depth);
            f.x += (float) Math.sin(f.phase) * 7 * k * dt;
            f.y += f.speed * dt;
            int c = (int) f.x;
            float level = c >= 0 && c < width ? snow[c] : 0;
            if (f.y >= ground - level) {
                addSnow(f.x, (2 + f.depth * 5) * k * k, 3 * k);
                reset(f);
            }
        }
        for (int i = 0; i < width; i++) {
            snow[i] = Math.min(13f * k, snow[i] + dt * 0.12f * k);
        }
        settle();

        for (int i = crumbs.size() - 1; i >= 0; i--) {
            Crumb c = crumbs.get(i);
            c.vy += 260 * k * dt;
            c.x += c.vx * dt;
            c.y += c.vy * dt;
            int col = Math.max(0, Math.min(width - 1, (int) c.x));
            if (c.y >= ground - snow[col]) {
                addSnow(col, c.amount, 2 * k);
                crumbs.remove(i);
            }
        }

        if (held != null) carry(dt, mouseX, mouseY);

        // снизу вверх, чтобы опора уже стояла на месте
        List<Ball> order = new ArrayList<>(balls);
        order.sort(Comparator.comparingDouble((Ball b) -> -b.y));
        for (Ball b : order) {
            if (b != held) fall(b, dt);
        }
    }

    /** Крутые склоны осыпаются. */
    private void settle() {
        float slope = 0.8f;
        for (int i = 0; i < width - 1; i++) {
            float diff = snow[i] - snow[i + 1];
            if (Math.abs(diff) > slope) {
                float move = (Math.abs(diff) - slope) * 0.4f * Math.signum(diff);
                snow[i] -= move;
                snow[i + 1] += move;
            }
        }
    }

    private void carry(float dt, float mouseX, float mouseY) {
        float x = Math.max(held.r, Math.min(width - held.r, mouseX));
        int col = Math.max(0, Math.min(width - 1, (int) x));
        float floor = ground - snow[col] * 0.4f - held.r;
        float y = Math.min(mouseY, floor);
        // катим по снегу: чем толще слой, тем быстрее растёт ком
        if (y >= floor - 3 * k && x != held.x) {
            float got = x > held.x ? take(held.x, x, 0.8f) : take(x, held.x, 0.8f);
            float grown = (float) Math.sqrt(held.r * held.r + got / Math.PI);
            held.r = Math.min(15f * k, grown);
        }
        // скорость руки нужна для броска
        held.vx = held.vx * 0.6f + (x - held.x) / dt * 0.4f;
        held.vy = held.vy * 0.6f + (y - held.y) / dt * 0.4f;
        held.x = x;
        held.y = y;
    }

    private void fall(Ball b, float dt) {
        b.vy += 320 * k * dt;
        b.x += b.vx * dt;
        b.y += b.vy * dt;
        b.support = null;

        if (b.x < b.r || b.x > width - b.r) {
            b.x = Math.max(b.r, Math.min(width - b.r, b.x));
            b.vx *= -0.4f;
        }

        for (Ball o : balls) {
            if (o == b || o == held || o.y <= b.y) continue;
            float dx = b.x - o.x, dy = b.y - o.y;
            float min = (b.r + o.r) * 0.88f; // комья чуть вминаются друг в друга
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            if (dist >= min || dist < 0.01f) continue;
            if (Math.abs(dx) < o.r * 0.55f) { // легло ровно: держится
                b.y = o.y - (float) Math.sqrt(min * min - dx * dx);
                b.support = o;
                b.vx = 0;
                b.vy = 0;
            } else { // скатывается вбок
                b.x = o.x + dx / dist * min;
                b.y = o.y + dy / dist * min;
                b.vx += dx / dist * 90 * k * dt;
                b.vy *= 0.6f;
            }
        }

        int col = Math.max(0, Math.min(width - 1, (int) b.x));
        float floor = ground - snow[col] * 0.4f - b.r;
        if (b.y >= floor) {
            b.y = floor;
            b.vy = b.vy > 90 * k ? -b.vy * 0.2f : 0;
            b.vx *= (float) Math.pow(0.02, dt);
        }
    }

    private void draw(DrawContext context) {
        context.getMatrices().pushMatrix();
        context.getMatrices().scale(1f / k, 1f / k);

        // дальние снежинки за сугробом
        for (Flake f : flakes) if (f.depth < 0.6f) drawFlake(context, f);

        for (int x = 0; x < width; x++) {
            int h = Math.round(snow[x]);
            if (h <= 0) continue;
            int top = ground - h;
            context.fill(x, top, x + 1, ground, 0xFFE6EDF7);
            context.fill(x, top, x + 1, top + Math.min(h, k), 0xFFFFFFFF);
            context.fill(x, ground - Math.min(h, k), x + 1, ground, 0xFFB9C8DE);
            int noise = (x * 7919) % 97;
            if (h > 3 * k) {
                int y = top + k + noise % (h - 2 * k);
                context.fill(x, y, x + 1, y + 1, noise % 2 == 0 ? 0xFFFFFFFF : 0xFFCBD8EA);
            }
        }

        for (Ball b : balls) drawBall(context, b);
        for (Ball b : balls) if (isHead(b)) drawFace(context, b);
        for (Crumb c : crumbs) {
            int x = (int) c.x, y = (int) c.y;
            context.fill(x, y, x + c.size, y + c.size, 0xFFF2F6FC);
        }
        for (Flake f : flakes) if (f.depth >= 0.6f) drawFlake(context, f);

        context.getMatrices().popMatrix();
    }

    private void drawFlake(DrawContext context, Flake f) {
        int x = (int) f.x, y = (int) f.y;
        int alpha = 90 + (int) (f.depth * 165);
        int color = (alpha << 24) | 0xFFFFFF;
        if (f.depth > 0.85f) { // крупные крестиком
            context.fill(x - 2, y, x + 3, y + 1, color);
            context.fill(x, y - 2, x + 1, y + 3, color);
            context.fill(x - 1, y - 1, x + 2, y + 2, color);
        } else {
            int size = f.depth > 0.5f ? 2 : 1;
            context.fill(x, y, x + size, y + size, color);
        }
    }

    private void drawBall(DrawContext context, Ball b) {
        int x = Math.round(b.x), y = Math.round(b.y), r = Math.round(b.r);
        // от тени к блику: круги всё меньше и смещены вверх-влево
        circle(context, x, y, r, 0xFF9DB0CC);
        circle(context, x - r / 14, y - r / 12, r * 92 / 100, 0xFFC3D2E8);
        circle(context, x - r / 8, y - r / 7, r * 78 / 100, 0xFFDFE8F5);
        circle(context, x - r / 5, y - r / 4, r * 56 / 100, 0xFFF3F7FD);
        circle(context, x - r / 4, y - r / 3, r * 28 / 100, 0xFFFFFFFF);
        // зернистость
        Random grain = new Random(System.identityHashCode(b));
        for (int i = 0; i < r * 2; i++) {
            double a = grain.nextDouble() * Math.PI * 2, d = Math.sqrt(grain.nextDouble()) * (r - 2);
            int px = x + (int) (Math.cos(a) * d), py = y + (int) (Math.sin(a) * d);
            context.fill(px, py, px + 1, py + 1, i % 2 == 0 ? 0xFFFFFFFF : 0xFFB4C5DF);
        }
    }

    /** Верхний ком из трёх получает лицо и ведро. */
    private boolean isHead(Ball b) {
        if (b.support == null || b.support.support == null) return false;
        for (Ball o : balls) if (o.support == b) return false;
        return true;
    }

    private void drawFace(DrawContext context, Ball b) {
        int x = Math.round(b.x), y = Math.round(b.y), r = Math.round(b.r);
        int eye = Math.max(1, r / 7);
        circle(context, x - r / 3, y - r / 5, eye, 0xFF1C1C22);
        circle(context, x + r / 4, y - r / 5, eye, 0xFF1C1C22);
        for (int i = 0; i < r; i++) { // морковка
            int half = Math.max(0, (r - i) / 6);
            context.fill(x + i, y + r / 10 - half, x + i + 1, y + r / 10 + half + 1, i % 4 == 3 ? 0xFFD96A0B : 0xFFFF8C1A);
        }
        for (int i = -2; i <= 2; i++) { // рот из угольков
            circle(context, x + i * r / 7, y + r / 2 - Math.abs(i) * r / 12, Math.max(0, eye / 2), 0xFF1C1C22);
        }
        int rim = y - r * 3 / 4;
        for (int i = 0; i < r; i++) { // ведро
            int half = r * 7 / 10 - i / 4;
            context.fill(x - half, rim - i - 1, x + half + 1, rim - i, 0xFF8C5530);
            context.fill(x - half, rim - i - 1, x - half / 2, rim - i, 0xFFB0764A);
        }
        context.fill(x - r * 4 / 5, rim - 1, x + r * 4 / 5, rim + Math.max(1, r / 8), 0xFF5E371E);
    }

    private void circle(DrawContext context, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int half = (int) Math.sqrt(r * r - dy * dy + r * 0.8f);
            context.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }
}
