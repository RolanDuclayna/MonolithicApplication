package campus;

import java.time.*;
import java.util.*;

record User(String id, String name, Role role) {
    void require(Role expected) {
        if (role != expected) throw new RuleViolation("This action requires a " + expected.label + " account.");
    }
}

enum Role {
    STUDENT("student"), STAFF("staff");
    final String label;
    Role(String label) { this.label = label; }
}

final class RuleViolation extends RuntimeException {
    RuleViolation(String message) { super(message); }
}

record TimeWindow(Instant start, Instant end) {
    void validate(Instant now) {
        if (!end.isAfter(start)) throw new RuleViolation("Return time must be after pickup time.");
        if (start.isBefore(now)) throw new RuleViolation("Choose a pickup time in the future.");
    }

    boolean overlaps(TimeWindow other) {
        return start.isBefore(other.end()) && other.start().isBefore(end);
    }

    boolean contains(Instant time) {
        return !time.isBefore(start) && time.isBefore(end);
    }
}

// Composite
interface Equipment {
    String id();
    String name();
    String description();
    List<EquipmentItem> physicalItems();
}

record EquipmentItem(String id, String name, LoanPolicy policy) implements Equipment {
    @Override public String description() { return policy.description(); }
    @Override public List<EquipmentItem> physicalItems() { return List.of(this); }
}

record EquipmentKit(String id, String name, List<Equipment> components) implements Equipment {
    EquipmentKit { components = List.copyOf(components); }

    @Override public List<EquipmentItem> physicalItems() {
        Map<String, EquipmentItem> items = new LinkedHashMap<>();
        for (Equipment component : components) {
            for (EquipmentItem item : component.physicalItems()) items.put(item.id(), item);
        }
        return List.copyOf(items.values());
    }

    @Override public String description() {
        return String.join(" + ", physicalItems().stream().map(EquipmentItem::name).toList());
    }
}

// Strategy
interface LoanPolicy {
    void validate(TimeWindow window, String equipmentName, ZoneId campusZone);
    String description();
}

record MaximumHours(long hours) implements LoanPolicy {
    @Override public void validate(TimeWindow window, String equipmentName, ZoneId campusZone) {
        if (Duration.between(window.start(), window.end()).compareTo(Duration.ofHours(hours)) > 0) {
            throw new RuleViolation(equipmentName + " can be reserved for up to " + hours + " hours.");
        }
    }

    @Override public String description() { return "Up to " + hours + " hours"; }
}

final class SameDayLaptopLoan implements LoanPolicy {
    private final MaximumHours limit = new MaximumHours(8);

    @Override public void validate(TimeWindow window, String equipmentName, ZoneId campusZone) {
        limit.validate(window, equipmentName, campusZone);
        if (!window.start().atZone(campusZone).toLocalDate().equals(window.end().atZone(campusZone).toLocalDate())) {
            throw new RuleViolation(equipmentName + " must be returned on the same campus day.");
        }
    }

    @Override public String description() { return "Up to 8 hours, same-day return"; }
}

// State
enum ReservationState {
    CONFIRMED("Confirmed") {
        @Override ReservationState cancel() { return CANCELLED; }
        @Override ReservationState checkOut() { return CHECKED_OUT; }
    },
    CHECKED_OUT("Checked out") {
        @Override ReservationState checkIn() { return RETURNED; }
    },
    RETURNED("Returned"), CANCELLED("Canceled");

    final String label;
    ReservationState(String label) { this.label = label; }

    ReservationState cancel() { throw new RuleViolation("Only a confirmed reservation can be canceled."); }
    ReservationState checkOut() { throw new RuleViolation("Only a confirmed reservation can be checked out."); }
    ReservationState checkIn() { throw new RuleViolation("Only checked-out equipment can be checked in."); }
    boolean blocksReservations() { return this == CONFIRMED || this == CHECKED_OUT; }
}

record Reservation(long id, String studentId, String equipmentId, List<String> itemIds,
                   TimeWindow window, ReservationState state, Instant checkedOutAt, Instant returnedAt) {
    Reservation { itemIds = List.copyOf(itemIds); }

    Reservation cancel() {
        return new Reservation(id, studentId, equipmentId, itemIds, window, state.cancel(), checkedOutAt, returnedAt);
    }

    Reservation checkOut(Instant at) {
        return new Reservation(id, studentId, equipmentId, itemIds, window, state.checkOut(), at, returnedAt);
    }

    Reservation checkIn(Instant at) {
        return new Reservation(id, studentId, equipmentId, itemIds, window, state.checkIn(), checkedOutAt, at);
    }
}

record HandoffEvent(long reservationId, ReservationState action, String staffId, Instant occurredAt) {}
