package campus;

import java.awt.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.*;

public final class CheckoutTests {
    private static final Instant NOW = Instant.parse("2032-02-03T16:00:00Z");
    private static final Instant START = NOW.plusSeconds(7200);
    private static final Instant END = START.plusSeconds(3600);
    private static final TimeWindow WINDOW = new TimeWindow(START, END);
    private static int passed;

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            bookingWorker(Path.of(args[0]), args[1]);
            return;
        }
        System.out.println("Unit tests");
        test("Overlaps reject partial, identical, and contained windows", CheckoutTests::overlaps);
        test("Touching endpoints remain available", CheckoutTests::backToBack);
        test("Invalid or past windows are rejected", CheckoutTests::windowValidation);
        test("Checkout and return follow reservation state", CheckoutTests::states);
        test("Kits resolve to unique physical inventory IDs", CheckoutTests::kitComposition);
        test("Loan policies apply the duration and local-day rules", CheckoutTests::loanPolicies);
        System.out.println("\nAcceptance tests");
        test("Two Swing sessions reject overlap and allow an adjacent booking", CheckoutTests::swingBooking);
        test("Two Java processes racing for one slot save exactly one booking", CheckoutTests::simultaneousBooking);
        test("Staff checkout, late return, and audit history survive reopening", CheckoutTests::swingHandoff);
        test("A late loan prevents the next checkout until check-in", CheckoutTests::lateLoan);
        test("A kit conflicts in both directions and cancellation releases its slot", CheckoutTests::kitBookings);
        System.out.println("\n" + passed + " tests passed.");
    }

    private static void overlaps() {
        for (TimeWindow overlapping : List.of(minutes(-30, 15), minutes(45, 90), minutes(15, 35),
                                               minutes(-30, 90), WINDOW)) {
            check(WINDOW.overlaps(overlapping), "Expected overlap with " + overlapping);
        }
    }

    private static void backToBack() {
        check(!WINDOW.overlaps(minutes(-60, 0)), "Earlier adjacent window overlaps");
        check(!WINDOW.overlaps(minutes(60, 120)), "Later adjacent window overlaps");
    }

    private static void windowValidation() {
        rejected("after pickup", () -> minutes(15, 15).validate(NOW));
        rejected("after pickup", () -> minutes(20, 10).validate(NOW));
        rejected("future", () -> minutes(-180, -60).validate(NOW));
    }

    private static void states() {
        equal(ReservationState.CHECKED_OUT, ReservationState.CONFIRMED.checkOut());
        equal(ReservationState.RETURNED, ReservationState.CHECKED_OUT.checkIn());
        equal(ReservationState.CANCELLED, ReservationState.CONFIRMED.cancel());
        rejected("checked-out", ReservationState.CONFIRMED::checkIn);
        rejected("confirmed", ReservationState.CHECKED_OUT::checkOut);
        rejected("confirmed", ReservationState.CANCELLED::checkOut);
        rejected("checked-out", ReservationState.RETURNED::checkIn);
    }

    private static void kitComposition() {
        EquipmentItem camera = new EquipmentItem("CAM", "Camera", new MaximumHours(24));
        EquipmentItem tripod = new EquipmentItem("TRI", "Tripod", new MaximumHours(48));
        EquipmentKit kit = new EquipmentKit("KIT", "Camera kit", List.of(camera, tripod, camera));
        equal(List.of(camera, tripod), kit.physicalItems());
    }

    private static void loanPolicies() {
        ZoneId zone = ZoneOffset.UTC;
        new MaximumHours(24).validate(minutes(0, 1440), "Camera", zone);
        rejected("24 hours", () -> new MaximumHours(24).validate(minutes(0, 1441), "Camera", zone));
        rejected("same campus day", () -> new SameDayLaptopLoan().validate(minutes(300, 420), "Laptop", zone));
        rejected("8 hours", () -> new SameDayLaptopLoan().validate(minutes(-240, 241), "Laptop", zone));
    }

    private static void swingBooking() throws Exception {
        inWorkspace((data, clock) -> SwingUtilities.invokeAndWait(() -> {
            CheckoutApplication app = new CheckoutApplication(data, clock);
            CheckoutPanel alex = login(app, "alex");
            CheckoutPanel jordan = login(app, "jordan");
            setWindow(alex, WINDOW);
            setWindow(jordan, minutes(30, 90));
            click(alex, "availability");
            click(jordan, "availability");
            reserve(alex, "CAM-12");
            feedback(alex, "confirmed");
            reserve(jordan, "CAM-12");
            feedback(jordan, "already reserved");
            click(jordan, "availability");
            JTable inventory = component(jordan, "inventory", JTable.class);
            int camera = rowWith(inventory, 1, "CAM-12");
            check(inventory.getValueAt(camera, 3).toString().contains("already reserved"), "Availability hid the conflict");
            setWindow(jordan, minutes(60, 120));
            reserve(jordan, "CAM-12");
            feedback(jordan, "confirmed");
            equal(1, component(alex, "studentReservations", JTable.class).getRowCount());
            equal(2, app.reservations(user(app, "casey")).size());
        }));
    }

    private static void simultaneousBooking() throws Exception {
        inWorkspace((data, clock) -> {
            Process alex = startWorker(data, "alex");
            Process jordan = null;
            try {
                jordan = startWorker(data, "jordan");
                Path directory = data.getParent();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while ((!Files.exists(directory.resolve("alex.ready")) || !Files.exists(directory.resolve("jordan.ready")))
                       && System.nanoTime() < deadline) Thread.sleep(10);
                check(Files.exists(directory.resolve("alex.ready")) && Files.exists(directory.resolve("jordan.ready")),
                      "Booking workers failed to start");
                Files.createFile(directory.resolve("go"));
                check(alex.waitFor(10, TimeUnit.SECONDS) && jordan.waitFor(10, TimeUnit.SECONDS), "Booking workers timed out");
                equal(List.of(0, 3), List.of(alex.exitValue(), jordan.exitValue()).stream().sorted().toList());
                CheckoutApplication reopened = new CheckoutApplication(data, clock);
                equal(1, reopened.reservations(user(reopened, "casey")).size());
            } finally {
                stop(alex);
                if (jordan != null) stop(jordan);
            }
        });
    }

    private static Process startWorker(Path data, String username) throws IOException {
        String java = ProcessHandle.current().info().command().orElse("java");
        return new ProcessBuilder(java, "-classpath", System.getProperty("java.class.path"),
                                  CheckoutTests.class.getName(), data.toString(), username).inheritIO().start();
    }

    private static void bookingWorker(Path data, String username) throws Exception {
        CheckoutApplication app = new CheckoutApplication(data, new MutableClock());
        User student = user(app, username);
        Files.createFile(data.getParent().resolve(username + ".ready"));
        Path go = data.getParent().resolve("go");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!Files.exists(go) && System.nanoTime() < deadline) Thread.sleep(10);
        check(Files.exists(go), "No start signal for booking worker");
        try {
            new ReserveEquipmentCommand(student, "CAM-12", WINDOW).execute(app);
        } catch (RuleViolation ex) {
            check(ex.getMessage().contains("already reserved"), ex.getMessage());
            System.exit(3);
        }
    }

    private static void stop(Process process) throws InterruptedException {
        if (process.isAlive()) process.destroyForcibly();
        check(process.waitFor(5, TimeUnit.SECONDS), "Booking worker did not stop");
    }

    private static void swingHandoff() throws Exception {
        inWorkspace((data, clock) -> SwingUtilities.invokeAndWait(() -> {
            CheckoutApplication app = new CheckoutApplication(data, clock);
            CheckoutPanel student = login(app, "alex");
            setWindow(student, WINDOW);
            reserve(student, "CAM-12");
            CheckoutPanel staffPanel = login(app, "casey");
            JTable desk = component(staffPanel, "staffReservations", JTable.class);
            desk.setRowSelectionInterval(0, 0);
            click(staffPanel, "checkin");
            feedback(staffPanel, "Only checked-out");
            click(staffPanel, "checkout");
            feedback(staffPanel, "reserved time window");
            clock.now = START;
            click(staffPanel, "checkout");
            equal("Checked out", desk.getValueAt(0, 5));
            click(staffPanel, "checkout");
            feedback(staffPanel, "Only a confirmed");
            clock.now = END.plusSeconds(900);
            click(staffPanel, "checkin");
            feedback(staffPanel, "checked in");
            equal("Returned", desk.getValueAt(0, 5));
            String history = component(staffPanel, "handoffHistory", JTextArea.class).getText();
            check(history.contains("Checked out by Casey Rivera") && history.contains("Returned by Casey Rivera"), history);
            click(staffPanel, "checkin");
            feedback(staffPanel, "Only checked-out");

            CheckoutApplication reopened = new CheckoutApplication(data, clock);
            User casey = user(reopened, "casey");
            Reservation saved = reopened.reservations(casey).get(0);
            equal(START, saved.checkedOutAt());
            equal(clock.now, saved.returnedAt());
            equal(List.of(new HandoffEvent(saved.id(), ReservationState.CHECKED_OUT, "casey", START),
                          new HandoffEvent(saved.id(), ReservationState.RETURNED, "casey", clock.now)),
                  reopened.desk(casey).handoffsFor(saved.id()));
        }));
    }

    private static void lateLoan() throws Exception {
        inWorkspace((data, clock) -> {
            CheckoutApplication app = new CheckoutApplication(data, clock);
            User alex = user(app, "alex"), jordan = user(app, "jordan"), staff = user(app, "casey");
            long first = new ReserveEquipmentCommand(alex, "CAM-12", WINDOW).execute(app);
            long second = new ReserveEquipmentCommand(jordan, "CAM-12", minutes(60, 120)).execute(app);
            clock.now = START;
            rejected("staff account", () -> new CheckOutEquipmentCommand(alex, first).execute(app));
            new CheckOutEquipmentCommand(staff, first).execute(app);
            clock.now = END;
            rejected("still checked out", () -> new CheckOutEquipmentCommand(staff, second).execute(app));
            new CheckInEquipmentCommand(staff, first).execute(app);
            new CheckOutEquipmentCommand(staff, second).execute(app);
            equal(ReservationState.CHECKED_OUT, app.reservations(staff).get(1).state());
        });
    }

    private static void kitBookings() throws Exception {
        inWorkspace((data, clock) -> {
            CheckoutApplication app = new CheckoutApplication(data, clock);
            User alex = user(app, "alex"), jordan = user(app, "jordan"), staff = user(app, "casey");
            long camera = new ReserveEquipmentCommand(alex, "CAM-12", WINDOW).execute(app);
            rejected("already reserved", () -> new ReserveEquipmentCommand(jordan, "KIT-01", WINDOW).execute(app));
            equal(1, app.reservations(staff).size());
            rejected("your own", () -> new CancelReservationCommand(jordan, camera).execute(app));
            new CancelReservationCommand(alex, camera).execute(app);
            new ReserveEquipmentCommand(jordan, "KIT-01", WINDOW).execute(app);
            rejected("already reserved", () -> new ReserveEquipmentCommand(alex, "TRI-03", WINDOW).execute(app));
            new ReserveEquipmentCommand(alex, "CAM-13", WINDOW).execute(app);
            equal(3, app.reservations(staff).size());
        });
    }

    private static CheckoutPanel login(CheckoutApplication app, String username) {
        CheckoutPanel panel = new CheckoutPanel(app);
        component(panel, "username", JTextField.class).setText(username);
        component(panel, "password", JPasswordField.class).setText(username + "-demo");
        click(panel, "login");
        return panel;
    }

    private static User user(CheckoutApplication app, String username) {
        return app.signIn(username, (username + "-demo").toCharArray());
    }

    private static void setWindow(CheckoutPanel panel, TimeWindow window) {
        component(panel, "pickup", JTextField.class).setText(SwingViews.DATE_INPUT.format(window.start().atOffset(ZoneOffset.UTC)));
        component(panel, "due", JTextField.class).setText(SwingViews.DATE_INPUT.format(window.end().atOffset(ZoneOffset.UTC)));
    }

    private static void reserve(CheckoutPanel panel, String equipment) {
        JTable inventory = component(panel, "inventory", JTable.class);
        int row = rowWith(inventory, 1, equipment);
        inventory.setRowSelectionInterval(row, row);
        click(panel, "reserve");
    }

    private static int rowWith(JTable table, int column, String text) {
        for (int index = 0; index < table.getRowCount(); index++) {
            if (text.equals(table.getValueAt(index, column))) return index;
        }
        throw new AssertionError("Missing table entry " + text);
    }

    private static void click(CheckoutPanel panel, String name) { component(panel, name, JButton.class).doClick(0); }

    private static void feedback(CheckoutPanel panel, String text) {
        String actual = component(panel, "feedback", JLabel.class).getText();
        check(actual.contains(text), "Expected feedback containing " + text + " but received " + actual);
    }

    private static <T extends Component> T component(Container root, String name, Class<T> type) {
        T match = find(root, name, type);
        if (match == null) throw new AssertionError("Missing Swing component " + name);
        return match;
    }

    private static <T extends Component> T find(Container root, String name, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child) && name.equals(child.getName())) return type.cast(child);
            if (child instanceof Container container) {
                T match = find(container, name, type);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void rejected(String reason, Runnable action) {
        try {
            action.run();
        } catch (RuleViolation ex) {
            check(ex.getMessage().contains(reason), "Unexpected rejection: " + ex.getMessage());
            return;
        }
        throw new AssertionError("Expected rejection: " + reason);
    }

    private static void equal(Object expected, Object actual) {
        check(expected.equals(actual), "Expected " + expected + " but received " + actual);
    }

    private static void check(boolean satisfied, String message) {
        if (!satisfied) throw new AssertionError(message);
    }

    private static void test(String name, TestCase task) throws Exception {
        task.run();
        passed++;
        System.out.println("  PASS  " + name);
    }

    private static TimeWindow minutes(long start, long end) {
        return new TimeWindow(START.plusSeconds(start * 60), START.plusSeconds(end * 60));
    }

    private static void inWorkspace(Workspace test) throws Exception {
        Path testRoot = Files.createDirectories(Path.of("build", "test-work")).toAbsolutePath().normalize();
        Path folder = Files.createTempDirectory(testRoot, "checkout-").toAbsolutePath().normalize();
        check(folder.getParent().equals(testRoot), "Unexpected test folder");
        try {
            test.run(folder.resolve("test.bin"), new MutableClock());
        } finally {
            List<Path> paths;
            try (var walk = Files.walk(folder)) {
                paths = walk.sorted(Comparator.reverseOrder()).toList();
            }
            for (Path path : paths) Files.deleteIfExists(path);
        }
    }

    @FunctionalInterface private interface TestCase { void run() throws Exception; }
    @FunctionalInterface private interface Workspace { void run(Path data, MutableClock clock) throws Exception; }

    private static final class MutableClock extends Clock {
        Instant now = NOW;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
