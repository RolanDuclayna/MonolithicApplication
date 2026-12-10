package campus;

import java.awt.BorderLayout;
import java.time.ZoneId;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

import static campus.SwingViews.*;

final class StaffPanel extends JPanel {
    private final CheckoutApplication app;
    private final User staff;
    private final ZoneId zone;
    private final TableRows<Reservation> rows;
    private final JTable reservations;
    private final JTextArea history = new JTextArea(4, 50);
    private DeskSnapshot desk;

    StaffPanel(CheckoutApplication app, User staff, CheckoutPanel shell) {
        super(new BorderLayout());
        this.app = app;
        this.staff = staff;
        zone = app.clock().getZone();
        setOpaque(false);

        rows = reservationRows(app, true);
        reservations = table("staffReservations", rows, 65, 152, 155, 165, 165, 112);
        history.setName("handoffHistory");
        history.setEditable(false);
        history.setLineWrap(true);
        history.setWrapStyleWord(true);
        history.setBorder(new EmptyBorder(8, 9, 8, 9));
        reservations.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) updateHistory();
        });

        JButton refresh = shell.button("Refresh reservations", "refresh", this::reload);
        JButton checkOut = shell.button("Check out selected", "checkout", () -> {
            Reservation row = requiredSelection(reservations, rows, "Select a reservation to check out.");
            new CheckOutEquipmentCommand(staff, row.id()).execute(app);
            reloadAndReselect(row.id());
            shell.message("Equipment checked out for reservation #" + row.id() + ".", false);
        });
        JButton checkIn = shell.button("Check in selected", "checkin", () -> {
            Reservation row = requiredSelection(reservations, rows, "Select a reservation to check in.");
            new CheckInEquipmentCommand(staff, row.id()).execute(app);
            reloadAndReselect(row.id());
            shell.message("Equipment checked in for reservation #" + row.id() + ".", false);
        });
        JLabel timeZone = new JLabel("Reservation times are shown in " + zone + ".");
        add(section("Checkout desk", reservations, actions(refresh, checkOut, checkIn), timeZone), BorderLayout.CENTER);

        JPanel historyPanel = stack(PAPER);
        historyPanel.setBorder(new EmptyBorder(11, 0, 0, 0));
        addLeft(historyPanel, heading("Handoff history", 15));
        JScrollPane historyScroll = new JScrollPane(history);
        historyScroll.setBorder(BorderFactory.createLineBorder(LINE));
        addLeft(historyPanel, historyScroll);
        add(historyPanel, BorderLayout.SOUTH);
        updateHistory();
    }

    void reload() {
        desk = app.desk(staff);
        rows.replace(desk.reservations());
        updateHistory();
    }

    private void reloadAndReselect(long reservationId) {
        reload();
        selectRow(reservations, rows, row -> row.id() == reservationId);
    }

    private void updateHistory() {
        Reservation row = selected(reservations, rows);
        if (row == null) {
            history.setText("Select a reservation to see its handoff history.");
            return;
        }
        List<String> lines = desk.handoffsFor(row.id()).stream()
            .map(event -> event.action().label + " by " + app.userName(event.staffId()) +
                          " at " + format(event.occurredAt(), zone))
            .toList();
        history.setText(lines.isEmpty() ? "No handoffs recorded for this reservation." : String.join("\n", lines));
    }
}
