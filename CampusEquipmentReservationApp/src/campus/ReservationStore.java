package campus;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;

final class ReservationStore {
    private static final String FORMAT = "CampusCheckout/1";
    private static final Object JVM_LOCK = new Object();
    private final Path dataPath;
    private final Path lockPath;

    ReservationStore(Path path) {
        dataPath = path.toAbsolutePath().normalize();
        lockPath = dataPath.resolveSibling(dataPath.getFileName() + ".lock");
    }

    <T> T read(Function<Snapshot, T> action) { return locked(action, false); }

    <T> T write(Function<Snapshot, T> action) { return locked(action, true); }

    private <T> T locked(Function<Snapshot, T> action, boolean write) {
        // File locks coordinate separate app processes. This monitor also queues threads in this JVM.
        synchronized (JVM_LOCK) {
            try {
                Files.createDirectories(dataPath.getParent());
                try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                     FileLock lock = channel.lock()) {
                    Snapshot snapshot = load();
                    T result = action.apply(snapshot);
                    if (write) save(snapshot);
                    return result;
                }
            } catch (IOException ex) {
                throw new UncheckedIOException("Could not access saved campus checkout data.", ex);
            }
        }
    }

    private Snapshot load() throws IOException {
        Snapshot snapshot = new Snapshot();
        if (Files.notExists(dataPath)) return snapshot;
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(dataPath)))) {
            if (!FORMAT.equals(in.readUTF())) throw new IOException("Unrecognized checkout data format.");
            snapshot.nextId = in.readLong();
            int reservationCount = readCount(in);
            for (int index = 0; index < reservationCount; index++) {
                Reservation reservation = readReservation(in);
                snapshot.reservations.put(reservation.id(), reservation);
            }
            int handoffCount = readCount(in);
            for (int index = 0; index < handoffCount; index++) {
                snapshot.handoffs.add(new HandoffEvent(in.readLong(), readState(in), in.readUTF(), readTime(in)));
            }
            if (in.read() != -1) throw new IOException("Unexpected trailing checkout data.");
        }
        return snapshot;
    }

    private void save(Snapshot snapshot) throws IOException {
        Path temporary = Files.createTempFile(dataPath.getParent(), ".checkout-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE);
                 var out = new DataOutputStream(new BufferedOutputStream(Channels.newOutputStream(channel)))) {
                out.writeUTF(FORMAT);
                out.writeLong(snapshot.nextId);
                out.writeInt(snapshot.reservations.size());
                for (Reservation reservation : snapshot.reservations.values()) writeReservation(out, reservation);
                out.writeInt(snapshot.handoffs.size());
                for (HandoffEvent event : snapshot.handoffs) {
                    out.writeLong(event.reservationId());
                    out.writeUTF(event.action().name());
                    out.writeUTF(event.staffId());
                    writeTime(out, event.occurredAt());
                }
                out.flush();
                channel.force(true);
            }
            Files.move(temporary, dataPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Reservation readReservation(DataInputStream in) throws IOException {
        long id = in.readLong();
        String student = in.readUTF();
        String equipment = in.readUTF();
        int itemCount = readCount(in);
        List<String> items = new ArrayList<>();
        for (int index = 0; index < itemCount; index++) items.add(in.readUTF());
        TimeWindow window = new TimeWindow(readTime(in), readTime(in));
        return new Reservation(id, student, equipment, items, window, readState(in), readTime(in), readTime(in));
    }

    private static void writeReservation(DataOutputStream out, Reservation reservation) throws IOException {
        out.writeLong(reservation.id());
        out.writeUTF(reservation.studentId());
        out.writeUTF(reservation.equipmentId());
        out.writeInt(reservation.itemIds().size());
        for (String item : reservation.itemIds()) out.writeUTF(item);
        writeTime(out, reservation.window().start());
        writeTime(out, reservation.window().end());
        out.writeUTF(reservation.state().name());
        writeTime(out, reservation.checkedOutAt());
        writeTime(out, reservation.returnedAt());
    }

    private static ReservationState readState(DataInputStream in) throws IOException {
        String name = in.readUTF();
        try {
            return ReservationState.valueOf(name);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Unrecognized saved reservation status.", ex);
        }
    }

    private static int readCount(DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < 0) throw new IOException("Invalid entry count in checkout data.");
        return count;
    }

    private static Instant readTime(DataInputStream in) throws IOException {
        return in.readBoolean() ? Instant.ofEpochSecond(in.readLong(), in.readInt()) : null;
    }

    private static void writeTime(DataOutputStream out, Instant time) throws IOException {
        out.writeBoolean(time != null);
        if (time != null) {
            out.writeLong(time.getEpochSecond());
            out.writeInt(time.getNano());
        }
    }

    static final class Snapshot {
        private long nextId = 1;
        private final Map<Long, Reservation> reservations = new LinkedHashMap<>();
        private final List<HandoffEvent> handoffs = new ArrayList<>();

        List<Reservation> reservations() { return List.copyOf(reservations.values()); }
        List<HandoffEvent> handoffs() { return List.copyOf(handoffs); }

        Set<String> bookedItemIds(TimeWindow window) {
            Set<String> booked = new HashSet<>();
            for (Reservation row : reservations.values()) {
                if (row.state().blocksReservations() && row.window().overlaps(window)) {
                    booked.addAll(row.itemIds());
                }
            }
            return booked;
        }

        Reservation reservation(long id) {
            Reservation result = reservations.get(id);
            if (result == null) throw new RuleViolation("Reservation was not found.");
            return result;
        }

        long reserve(User student, Equipment equipment, TimeWindow window) {
            long id = nextId++;
            List<String> physicalIds = equipment.physicalItems().stream().map(EquipmentItem::id).toList();
            replace(new Reservation(id, student.id(), equipment.id(), physicalIds, window,
                                    ReservationState.CONFIRMED, null, null));
            return id;
        }

        void replace(Reservation updated) { reservations.put(updated.id(), updated); }
        void audit(HandoffEvent event) { handoffs.add(event); }
    }
}
