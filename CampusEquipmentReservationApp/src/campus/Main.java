package campus;

import java.awt.Dimension;
import java.nio.file.Path;
import java.time.Clock;
import javax.swing.*;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("--help")) {
            System.out.println("Usage: java -jar campus-checkout.jar [--data path]");
            return;
        }
        if (args.length != 0 && (args.length != 2 || !args[0].equals("--data"))) {
            System.err.println("Usage: java -jar campus-checkout.jar [--data path]");
            System.exit(2);
        }
        Path data = args.length == 2 ? Path.of(args[1]) : Path.of("data", "campus-checkout.bin");
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Campus Equipment Checkout");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setContentPane(new CheckoutPanel(new CheckoutApplication(data, Clock.systemDefaultZone())));
            frame.setMinimumSize(new Dimension(900, 650));
            frame.setSize(1100, 745);
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        });
    }
}
