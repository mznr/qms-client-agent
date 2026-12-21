package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.ui.AppFonts;
import com.zafta.client.agent.ui.theme.AppTheme;
import com.zafta.client.agent.ui.theme.DialogChrome;
import com.zafta.client.agent.ui.theme.VectorIcons;

import javax.swing.*;
import java.awt.*;

public class HelpDialog extends JDialog {

    public HelpDialog(JFrame parent) {
        super(parent, "راهنمای کلیدهای میانبر", true);
        init();
    }

    private void init() {
        setResizable(false);

        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(AppTheme.surface());
        grid.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.border()),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)
        ));

        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(5, 6, 5, 6);

        String[][] rows = {
                {"CTRL + Right", "فراخوانی نوبت بعدی"},
                {"CTRL + LEFT", "تعداد افراد منتظر در صف"},
                {"CTRL + UP", "فراخوانی مجدد آخرین شماره"},
                {"CTRL + DOWN", "فعال/غیرفعال انتظار"},
                {"ALT + UP", "اعمال تنظیمات نمایشگر"},
                {"ALT + DOWN", "فراخوانی نوبت دلخواه"},
                {"ALT + Right", "اطلاعات نرم‌افزار"}
        };

        for (int i = 0; i < rows.length; i++) {
            c.gridy = i;
            c.gridx = 0;
            c.weightx = 0.0;
            c.anchor = GridBagConstraints.WEST;
            grid.add(DialogChrome.createKeycap(rows[i][0]), c);

            c.gridx = 1;
            c.weightx = 1.0;
            c.anchor = GridBagConstraints.EAST;
            JLabel desc = new JLabel(rows[i][1], SwingConstants.RIGHT);
            desc.setFont(AppFonts.PERSIAN.deriveFont(12.5f));
            desc.setForeground(AppTheme.text());
            grid.add(desc, c);
        }

        JButton ok = new JButton("متوجه شدم");
        ok.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        ok.setBackground(AppTheme.primary());
        ok.setForeground(Color.WHITE);
        ok.setFocusPainted(false);
        ok.addActionListener(e -> dispose());

        JPanel body = new JPanel(new BorderLayout(0, 10));
        body.setBackground(AppTheme.bg());
        body.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));
        body.add(grid, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        footer.setOpaque(false);
        footer.add(ok);
        body.add(footer, BorderLayout.SOUTH);

        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(AppTheme.bg());
        main.add(DialogChrome.createGradientBanner(
                "راهنمای کلیدهای میانبر",
                "کلیدهای سریع فراخوانی و کنترل باجه",
                VectorIcons.help(20, Color.WHITE)
        ), BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);

        setContentPane(main);
        getRootPane().setDefaultButton(ok);
        pack();
        setMinimumSize(new Dimension(390, getHeight()));
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }
}
