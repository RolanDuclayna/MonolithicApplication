package campus;

import java.time.*;
import java.util.*;

// Observer
interface HandoffListener {
    void onHandoff(HandoffEvent event, ReservationStore.Snapshot snapshot);
}

final class HandoffEvents {
    private final List<HandoffListener> listeners = new ArrayList<>();
    void subscribe(HandoffListener listener) { listeners.add(listener); }
    void publish(HandoffEvent event, ReservationStore.Snapshot snapshot) {
        for (HandoffListener listener : listeners) listener.onHandoff(event, snapshot);
    }
}

// Facade
final class CheckoutFacade {
    private final ReservationStore store;
    private final HandoffEvents events;
    private final Clock clock;

    CheckoutFacade(ReservationStore store, HandoffEvents events, Clock clock) {
        this.store = store;
        this.events = events;
        this.clock = clock;
    }

    void checkOut(User staff, long id) {
        staff.require(Role.STAFF);
        store.write(snapshot -> {
            Reservation reservation = snapshot.reservation(id);
            Instant now = clock.instant();
            Reservation updated = reservation.checkOut(now);
            if (!reservation.window().contains(now)) {
                throw new RuleViolation("Checkout is only available during the reserved time window.");
            }
            for (Reservation other : snapshot.reservations()) {
                if (other.state() == ReservationState.CHECKED_OUT &&
                    !Collections.disjoint(other.itemIds(), reservation.itemIds())) {
                    throw new RuleViolation("At least one item is still checked out to another borrower.");
                }
            }
            record(staff, updated, now, snapshot);
            return null;
        });
    }

    void checkIn(User staff, long id) {
        staff.require(Role.STAFF);
        store.write(snapshot -> {
            Instant now = clock.instant();
            record(staff, snapshot.reservation(id).checkIn(now), now, snapshot);
            return null;
        });
    }

    private void record(User staff, Reservation updated, Instant now, ReservationStore.Snapshot snapshot) {
        snapshot.replace(updated);
        events.publish(new HandoffEvent(updated.id(), updated.state(), staff.id(), now), snapshot);
    }
}
