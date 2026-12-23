package com.medbilling.core.staff;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Who is at this counter. Logins are off until the shop has an owner; then someone signs in with their PIN, and
 * only an owner may change settings and staff, cancel bills, edit items and correct stock.
 */
public final class Session {
    private final StaffRepository staff;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Staff current;

    public Session(StaffRepository staff) {
        this.staff = staff;
    }

    public StaffRepository staff() {
        return staff;
    }

    /** Runs after someone signs in, the counter locks, or the staff list changes, here or by sync. */
    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    public boolean loginsOn() {
        return staff.ownerExists();
    }

    /** Who is signed in, as they are on the staff list now. */
    public Optional<Staff> current() {
        Staff c = current;
        return c == null ? Optional.empty() : staff.find(c.id());
    }

    /** The signed-in person's name, kept on the bills they make; "" when nobody is signed in. */
    public String currentName() {
        return current().map(Staff::name).orElse("");
    }

    /** Whether owner-only actions are allowed: with logins off, or an owner signed in. */
    public boolean canManage() {
        return !loginsOn() || current().map(Staff::isOwner).orElse(false);
    }

    /** Signs the person in if the PIN is theirs. */
    public boolean signIn(UUID id, String pin) {
        Optional<Staff> who = staff.find(id);
        if (who.isEmpty() || !Pins.matches(pin, who.get().pinHash())) {
            return false;
        }
        current = who.get();
        changed();
        return true;
    }

    /** Nobody is signed in until someone types their PIN. */
    public void lock() {
        current = null;
        changed();
    }

    /** Adds someone; the shop's first owner is signed in at once, so whoever set logins up is not locked out. */
    public Staff add(String name, String pin, StaffRole role) {
        boolean first = !loginsOn();
        Staff added = staff.add(name, pin, role);
        if (first && added.isOwner()) {
            current = added;
        }
        changed();
        return added;
    }

    public void changePin(UUID id, String pin) {
        staff.changePin(id, pin);
        changed();
    }

    public void setRole(UUID id, StaffRole role) {
        staff.setRole(id, role);
        changed();
    }

    /** Removes someone; removing whoever is signed in locks the counter. */
    public void remove(UUID id) {
        staff.remove(id);
        Staff c = current;
        if (c != null && c.id().equals(id)) {
            current = null;
        }
        changed();
    }

    /**
     * The staff list changed on another counter and has arrived here: someone removed there is signed out here too,
     * and the listeners run, on the thread that applied the change.
     */
    public void staffChanged() {
        Staff c = current;
        if (c != null && staff.find(c.id()).isEmpty()) {
            current = null;
        }
        changed();
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }
}
