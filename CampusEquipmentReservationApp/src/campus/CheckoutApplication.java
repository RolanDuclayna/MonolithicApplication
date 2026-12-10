package campus;

import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

final class CheckoutApplication {
    private static final Comparator<Reservation> RESERVATION_ORDER =
        Comparator.comparing((Reservation row) -> row.window().start()).thenComparingLong(Reservation::id);
    private final Map<String, User> users = Map.of(
        "alex", new User("alex", "Alex Morgan", Role.STUDENT),
        "jordan", new User("jordan", "Jordan Lee", Role.STUDENT),
        "casey", new User("casey", "Casey Rivera", Role.STAFF)
    );
    private final Map<String, Equipment> catalog = createCatalog();
    private final ReservationStore store;
    private final Clock clock;
    private final ReservationService reservations;
    private final CheckoutFacade checkout;

    CheckoutApplication(Path path, Clock clock) {
        this.clock = clock;
        store = new ReservationStore(path);
        reservations = new ReservationService(store, clock);
        HandoffEvents events = new HandoffEvents();
        events.subscribe((event, snapshot) -> snapshot.audit(event));
        checkout = new CheckoutFacade(store, events, clock);
    }

    Clock clock() { return clock; }

    User signIn(String username, char[] password) {
        String id = username.strip().toLowerCase(Locale.ROOT);
        User user = users.get(id);
        if (user == null || !Arrays.equals((id + "-demo").toCharArray(), password)) {
            throw new RuleViolation("The username or password is incorrect.");
        }
        return user;
    }

    long reserve(User student, String equipmentId, TimeWindow window) {
        return reservations.reserve(student, equipment(equipmentId), window);
    }

    void cancel(User student, long id) { reservations.cancel(student, id); }
    void checkOut(User staff, long id) { checkout.checkOut(staff, id); }
    void checkIn(User staff, long id) { checkout.checkIn(staff, id); }

    List<Availability> availability(User student, TimeWindow window) {
        student.require(Role.STUDENT);
        return reservations.availability(catalog.values(), window);
    }

    List<Reservation> reservations(User actor) {
        return store.read(snapshot -> snapshot.reservations().stream()
            .filter(row -> actor.role() == Role.STAFF || row.studentId().equals(actor.id()))
            .sorted(RESERVATION_ORDER)
            .toList());
    }

    DeskSnapshot desk(User staff) {
        staff.require(Role.STAFF);
        return store.read(snapshot -> {
            List<Reservation> ordered = snapshot.reservations().stream().sorted(RESERVATION_ORDER).toList();
            Map<Long, List<HandoffEvent>> handoffs = snapshot.handoffs().stream().collect(
                Collectors.groupingBy(HandoffEvent::reservationId, Collectors.toUnmodifiableList())
            );
            return new DeskSnapshot(ordered, Map.copyOf(handoffs));
        });
    }

    String userName(String id) { return users.get(id).name(); }

    Equipment equipment(String id) {
        Equipment result = catalog.get(id);
        if (result == null) throw new RuleViolation("Equipment was not found.");
        return result;
    }

    private static Map<String, Equipment> createCatalog() {
        EquipmentItem camera12 = new EquipmentItem("CAM-12", "Camera 12", new MaximumHours(24));
        EquipmentItem camera13 = new EquipmentItem("CAM-13", "Camera 13", new MaximumHours(24));
        EquipmentItem laptop = new EquipmentItem("LAP-04", "Laptop 04", new SameDayLaptopLoan());
        EquipmentItem tripod = new EquipmentItem("TRI-03", "Tripod 03", new MaximumHours(48));
        EquipmentKit kit = new EquipmentKit("KIT-01", "Photography Kit 01", List.of(camera12, tripod));
        Map<String, Equipment> result = new LinkedHashMap<>();
        for (Equipment item : List.of(camera12, camera13, laptop, tripod, kit)) result.put(item.id(), item);
        return Collections.unmodifiableMap(result);
    }
}

record DeskSnapshot(List<Reservation> reservations, Map<Long, List<HandoffEvent>> handoffs) {
    List<HandoffEvent> handoffsFor(long reservationId) {
        return handoffs.getOrDefault(reservationId, List.of());
    }
}
