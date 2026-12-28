package app.lifepilot.desktop;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.nio.file.Path;
import java.util.concurrent.FutureTask;
import javax.swing.*;

/** Show setup before the normal sign-in screen, and keep the installer launch responsive. */
final class StartupWindow implements AutoCloseable {
    private JDialog dialog;

    boolean prepare(Path root) throws Exception {
        var setup = new FutureTask<Boolean>(() -> {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            if (!FirstRun.prepare(root)) return false;
            dialog = new JDialog();
            dialog.setTitle("LifePilot");
            dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            var panel = new JPanel(new BorderLayout(0, 16));
            panel.setBorder(BorderFactory.createEmptyBorder(22, 26, 22, 26));
            panel.add(new JLabel("Starting your workspace…   /   正在启动工作空间…"), BorderLayout.NORTH);
            var bar = new JProgressBar();
            bar.setPreferredSize(new Dimension(320, 8));
            bar.setIndeterminate(true);
            panel.add(bar, BorderLayout.CENTER);
            dialog.setContentPane(panel);
            dialog.pack();
            dialog.setResizable(false);
            dialog.setLocationRelativeTo(null);
            dialog.setVisible(true);
            return true;
        });
        SwingUtilities.invokeAndWait(setup);
        return setup.get();
    }

    @Override
    public void close() {
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
    }
}
