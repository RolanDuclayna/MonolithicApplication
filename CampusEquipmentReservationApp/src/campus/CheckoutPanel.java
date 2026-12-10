package campus;

import java.awt.*;
import java.io.UncheckedIOException;
import java.util.Arrays;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

import static campus.SwingViews.*;

final class CheckoutPanel extends JPanel {
    private final CheckoutApplication app;
    private User actor;
    private JLabel feedback;

    CheckoutPanel(CheckoutApplication app) {
        super(new BorderLayout());
        this.app = app;
        setBackground(PAPER);
        showLogin();
    }

    private void showLogin() {
        actor = null;
        JTextField username = new JTextField(20);
        username.setName("username");
        JPasswordField password = new JPasswordField(20);
        password.setName("password");
        JPanel card = stack(Color.WHITE);
        card.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(22, 26, 22, 26)));
        addLeft(card, heading("Sign in", 25));
        card.add(Box.createVerticalStrut(16));
        addLeft(card, field("Username", username));
        card.add(Box.createVerticalStrut(10));
        addLeft(card, field("Password", password));
        card.add(Box.createVerticalStrut(12));
        JButton login = button("Sign in", "login", () -> {
            char[] pass = password.getPassword();
            try {
                actor = app.signIn(username.getText(), pass);
                if (actor.role() == Role.STUDENT) showStudent();
                else showStaff();
            } finally {
                Arrays.fill(pass, '\0');
            }
        });
        login.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(login);
        username.addActionListener(event -> password.requestFocusInWindow());
        password.addActionListener(event -> login.doClick(0));
        card.add(Box.createVerticalStrut(16));
        addLeft(card, heading("Demo accounts", 14));
        addLeft(card, new JLabel("Student  •  alex / alex-demo"));
        addLeft(card, new JLabel("Student  •  jordan / jordan-demo"));
        addLeft(card, new JLabel("Staff       •  casey / casey-demo"));
        JPanel center = new JPanel(new GridBagLayout());
        center.setOpaque(false);
        center.add(card);
        screen(center);
        SwingUtilities.invokeLater(username::requestFocusInWindow);
    }

    private void showStudent() {
        StudentPanel student = new StudentPanel(app, actor, this);
        screen(student);
        handle(student::load);
    }

    private void showStaff() {
        StaffPanel staff = new StaffPanel(app, actor, this);
        screen(staff);
        handle(staff::reload);
    }

    private void screen(JComponent content) {
        removeAll();
        JPanel header = new JPanel(new BorderLayout(14, 0));
        header.setBackground(Color.WHITE);
        header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE),
            new EmptyBorder(12, 24, 12, 24)));
        header.add(heading("Campus Equipment Checkout", 20), BorderLayout.WEST);
        if (actor != null) {
            JPanel account = actions(new JLabel(actor.name()), button("Sign out", "logout", this::showLogin));
            header.add(account, BorderLayout.EAST);
        }
        add(header, BorderLayout.NORTH);
        JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.setBorder(new EmptyBorder(16, 24, 8, 24));
        body.add(content, BorderLayout.CENTER);
        feedback = new JLabel(" ");
        feedback.setName("feedback");
        feedback.setBorder(new EmptyBorder(12, 1, 4, 1));
        body.add(feedback, BorderLayout.SOUTH);
        add(body, BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    JButton button(String text, String name, Runnable action) {
        JButton button = new JButton(text);
        button.setName(name);
        button.setMargin(new Insets(6, 12, 6, 12));
        button.addActionListener(event -> handle(action));
        return button;
    }

    private void handle(Runnable action) {
        try {
            action.run();
        } catch (RuleViolation | UncheckedIOException ex) {
            message(ex.getMessage(), true);
        }
    }

    void message(String text, boolean error) {
        feedback.setForeground(error ? ERROR_TEXT : ACCENT);
        feedback.setText(text);
    }
}
