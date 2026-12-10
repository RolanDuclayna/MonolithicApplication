package campus;

import java.time.*;
import java.util.*;

record Availability(Equipment equipment, String issue) {
    boolean available() { return issue == null; }
}

record BookingRequest(Equipment equipment, TimeWindow window, Instant now, ZoneId zone, Set<String> bookedItemIds) {}

// Chain of Responsibility
abstract class BookingCheck {
    private final BookingCheck next;
    BookingCheck(BookingCheck next) { this.next = next; }

    final void validate(BookingRequest request) {
        check(request);
        if (next != null) next.validate(request);
    }

    abstract void check(BookingRequest request);
}

final class ValidTimeWindow extends BookingCheck {
    ValidTimeWindow(BookingCheck next) { super(next); }

    @Override void check(BookingRequest request) {
        request.window().validate(request.now());
    }
}

final class ValidDuration extends BookingCheck {
    ValidDuration(BookingCheck next) { super(next); }

    @Override void check(BookingRequest request) {
        for (EquipmentItem item : request.equipment().physicalItems()) {
            item.policy().validate(request.window(), item.name(), request.zone());
        }
    }
}

final class AvailableItems extends BookingCheck {
    AvailableItems() { super(null); }

    @Override void check(BookingRequest request) {
        for (EquipmentItem item : request.equipment().physicalItems()) {
            if (request.bookedItemIds().contains(item.id())) {
                throw new RuleViolation(item.name() + " is already reserved during that time.");
            }
        }
    }
}

final class ReservationService {
    private final ReservationStore store;
    private final Clock clock;
    private final BookingCheck bookingChecks = new ValidTimeWindow(new ValidDuration(new AvailableItems()));

    ReservationService(ReservationStore store, Clock clock) { this.store = store; this.clock = clock; }

    long reserve(User student, Equipment equipment, TimeWindow window) {
        student.require(Role.STUDENT);
        return store.write(snapshot -> {
            Instant now = clock.instant();
            Set<String> booked = snapshot.bookedItemIds(window);
            bookingChecks.validate(new BookingRequest(equipment, window, now, clock.getZone(), booked));
            return snapshot.reserve(student, equipment, window);
        });
    }

    void cancel(User student, long id) {
        student.require(Role.STUDENT);
        store.write(snapshot -> {
            Reservation reservation = snapshot.reservation(id);
            if (!reservation.studentId().equals(student.id())) {
                throw new RuleViolation("You can only cancel your own reservations.");
            }
            snapshot.replace(reservation.cancel());
            return null;
        });
    }

    List<Availability> availability(Collection<Equipment> catalog, TimeWindow window) {
        return store.read(snapshot -> {
            Instant now = clock.instant();
            window.validate(now);
            Set<String> booked = snapshot.bookedItemIds(window);
            List<Availability> rows = new ArrayList<>();
            for (Equipment equipment : catalog) {
                try {
                    bookingChecks.validate(new BookingRequest(equipment, window, now, clock.getZone(), booked));
                    rows.add(new Availability(equipment, null));
                } catch (RuleViolation ex) {
                    rows.add(new Availability(equipment, ex.getMessage()));
                }
            }
            return rows;
        });
    }
}
