package campus;

import java.awt.GridLayout;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.List;
import javax.swing.*;

import static campus.SwingViews.*;

final class StudentPanel extends JPanel {
    private final CheckoutApplication app;
    private final User student;
    private final ZoneId zone;
    private final JTextField pickup;
    private final JTextField due;
    private final JLabel checkedWindow = new JLabel(" ");
    private final TableRows<Availability> items = new TableRows<>(List.of(
        new Column<>("Equipment", row -> row.equipment().name()),
        new Column<>("Inventory ID", row -> row.equipment().id()),
        new Column<>("Loan details", row -> row.equipment().description()),
        new Column<>("Availability", row -> row.available() ? "Available" : row.issue())
    ));
    private final JTable inventory = table("inventory", items, 150, 105, 222, 360);
    private final TableRows<Reservation> bookings;

    StudentPanel(CheckoutApplication app, User student, CheckoutPanel shell) {
        super(new GridLayout(2, 1, 0, 16));
        this.app = app;
        this.student = student;
        zone = app.clock().getZone();
        setOpaque(false);

        LocalDateTime nextHour = LocalDateTime.ofInstant(app.clock().instant(), zone)
            .withMinute(0).withSecond(0).withNano(0).plusHours(1);
        pickup = timeField("pickup", nextHour);
        due = timeField("due", nextHour.plusHours(1));
        bookings = reservationRows(app, false);
        JTable reservations = table("studentReservations", bookings, 55, 175, 180, 180, 125);

        JPanel search = actions(
            field("Pickup (yyyy-MM-dd HH:mm)", pickup),
            field("Return (yyyy-MM-dd HH:mm)", due),
            shell.button("Check availability", "availability", () -> {
                refreshInventory();
                shell.message("Availability refreshed.", false);
            }),
            shell.button("Reserve selected", "reserve", () -> {
                Availability row = requiredSelection(inventory, items, "Select the equipment you want to reserve.");
                long id = new ReserveEquipmentCommand(student, row.equipment().id(), readWindow()).execute(app);
                load();
                shell.message("Reservation #" + id + " confirmed.", false);
            })
        );
        search.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 0));
        JPanel studentActions = actions(shell.button("Cancel selected reservation", "cancel", () -> {
            Reservation row = requiredSelection(reservations, bookings, "Select a reservation to cancel.");
            new CancelReservationCommand(student, row.id()).execute(app);
            bookings.replace(app.reservations(student));
            shell.message("Reservation #" + row.id() + " canceled. Check availability to see the released slot.", false);
        }));
        add(section("Browse equipment", inventory, search, checkedWindow));
        add(section("My reservations", reservations, studentActions, null));
    }

    void load() {
        bookings.replace(app.reservations(student));
        refreshInventory();
    }

    private void refreshInventory() {
        TimeWindow window = readWindow();
        Availability previous = selected(inventory, items);
        items.replace(app.availability(student, window));
        if (previous != null) {
            selectRow(inventory, items, row -> row.equipment().id().equals(previous.equipment().id()));
        }
        checkedWindow.setText("Availability for " + format(window.start(), zone) + " to " +
                              format(window.end(), zone) + "  •  " + zone);
    }

    private TimeWindow readWindow() {
        try {
            return new TimeWindow(parseTime(pickup.getText()), parseTime(due.getText()));
        } catch (DateTimeParseException ex) {
            throw new RuleViolation("Enter pickup and return times as yyyy-MM-dd HH:mm.");
        }
    }

    private Instant parseTime(String input) {
        LocalDateTime time = LocalDateTime.parse(input.strip(), DATE_INPUT);
        List<ZoneOffset> offsets = zone.getRules().getValidOffsets(time);
        if (offsets.size() != 1) throw new RuleViolation("Choose a time outside the daylight-saving clock change.");
        return time.toInstant(offsets.get(0));
    }
}
