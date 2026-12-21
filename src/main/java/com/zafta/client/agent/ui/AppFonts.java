package com.zafta.client.agent.ui;

import javax.swing.plaf.FontUIResource;
import java.awt.*;
import java.io.InputStream;

public final class AppFonts {

    public static final FontUIResource PERSIAN = loadBundledFont(
            "/fonts/AbarMidFaNum-Regular.ttf",
            Font.PLAIN,
            13f,
            "Tahoma"
    );

    public static final FontUIResource PERSIAN_BOLD = loadBundledFont(
            "/fonts/AbarHighFaNum-Bold.ttf",
            Font.BOLD,
            13.5f,
            "Tahoma"
    );

    public static final FontUIResource ENGLISH =
            new FontUIResource(new Font("Segoe UI", Font.PLAIN, 12));

    public static final FontUIResource MONO =
            new FontUIResource(new Font("Consolas", Font.PLAIN, 12));

    private static FontUIResource loadBundledFont(
            String resourcePath,
            int fallbackStyle,
            float size,
            String fallbackName
    ) {
        try (InputStream is = AppFonts.class.getResourceAsStream(resourcePath)) {
            if (is != null) {
                Font base = Font.createFont(Font.TRUETYPE_FONT, is);
                GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(base);
                return new FontUIResource(base.deriveFont(fallbackStyle, size));
            }
        } catch (Exception ignored) {
            // Safe fallback below
        }
        return new FontUIResource(new Font(fallbackName, fallbackStyle, Math.round(size)));
    }

    private AppFonts() {}
}
