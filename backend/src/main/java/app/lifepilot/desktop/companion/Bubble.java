package app.lifepilot.desktop.companion;

import java.awt.*;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Fixed local text only. Real task details stay inside the signed-in workspace. */
final class Bubble extends JPanel {
    private final boolean zh;
    private final Consumer<String> choose;
    private final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));

    Bubble(String kind, boolean zh, boolean still, Consumer<String> choose) {
        super(new BorderLayout(0, 10));
        this.zh = zh;
        this.choose = choose;
        setOpaque(false);
        setBorder(new EmptyBorder(12, 11, 14, 12));
        var top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        var brand = new JLabel("  LifePilot   /   "
                + switch (kind) {
                    case "check" -> l("专注回访", "Focus check-in");
                    case "plan" -> l("日程提醒", "Scheduled task");
                    case "later" -> l("稍后提醒", "Follow-up");
                    case "suggestion" -> l("建议时段", "Suggested time");
                    default -> l("桌面伙伴", "Desktop companion");
                });
        brand.setForeground(new Color(0x92E6D5));
        brand.setFont(font(12, Font.BOLD));
        top.add(brand, BorderLayout.WEST);
        var close = button("×", "close", false);
        close.getAccessibleContext().setAccessibleName(l("关闭", "Close"));
        top.add(close, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        var question = new JLabel(
                switch (kind) {
                    case "check" -> l("想回到刚才的任务，还是先休息？", "Return to your task or take a break?");
                    case "plan" -> l("有一项安排到时间了，现在方便吗？", "Ready to start your planned task?");
                    case "later" -> l("刚才那件事，现在要继续吗？", "Ready to pick up where you left off?");
                    case "suggestion" -> l("现在有个空档，要试一小步吗？", "Have time for a small first step?");
                    case "welcome" -> l("拖动我换位置，双击打开工作台。", "Drag to move. Double-click to open LifePilot.");
                    default -> l("想看看接下来的安排吗？", "What would you like to do next?");
                });
        question.setBorder(new EmptyBorder(0, 6, 4, 6));
        question.setFont(font(14, Font.PLAIN));
        question.setForeground(Color.WHITE);
        add(question, BorderLayout.CENTER);
        actions.setOpaque(false);
        if (kind.equals("menu") || kind.equals("welcome")) {
            actions.add(button(l("打开工作台", "Open LifePilot"), "open", true));
            actions.add(button(still ? l("开启动画", "Animate") : l("静态模式", "Still mode"), "motion", false));
            actions.add(button(l("隐藏", "Hide"), "hide", false));
        } else if (kind.equals("check")) {
            actions.add(button(l("查看任务", "View task"), "task", true));
            actions.add(button(l("我还在做", "Still working"), "correct", false));
            actions.add(button(l("暂时不用", "Not now"), "dismiss", false));
        } else {
            boolean suggested = kind.equals("suggestion");
            actions.add(button(l("先做 5 分钟", "Try 5 min"), "smaller", true));
            actions.add(
                    suggested
                            ? button(l("本次不需要", "No thanks"), "reject", false)
                            : button(l("10 分钟后", "In 10 min"), "later", false));
            actions.add(button(l("查看计划", "View plan"), "plan", false));
        }
        add(actions, BorderLayout.SOUTH);
    }

    private String l(String chinese, String english) {
        return zh ? chinese : english;
    }

    private Font font(int size, int weight) {
        return new Font(zh ? "Microsoft YaHei UI" : "Segoe UI", weight, size);
    }

    private JButton button(String label, String action, boolean primary) {
        var b = new JButton(label) {
            @Override
            protected void paintComponent(Graphics graphics) {
                var g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(
                        primary
                                ? (getModel().isRollover() ? Color.WHITE : new Color(0x94E8D1))
                                : new Color(getModel().isRollover() ? 0x38606A : 0x24444F));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 15, 15);
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        b.setName(action);
        b.setFont(font(13, Font.BOLD));
        b.setContentAreaFilled(false);
        b.setBorder(new EmptyBorder(6, 10, 7, 10));
        b.setForeground(primary ? new Color(0x103D3C) : Color.WHITE);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> choose.accept(action));
        return b;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        var g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(0x17464C), getWidth(), getHeight(), new Color(0x102832)));
        g.fillRoundRect(0, 0, getWidth(), getHeight(), 32, 32);
        g.dispose();
    }
}
