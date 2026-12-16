package com.witchersbestiary.session;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Server-thread consent scoped to the current roster. The caller owns eligibility and lifecycle. */
public final class ParticipantConsent {
    private final Set<UUID> confirmed = new HashSet<>();

    public void set(UUID actor, boolean ready) {
        if (ready) confirmed.add(actor);
        else confirmed.remove(actor);
    }

    public boolean has(UUID actor) { return confirmed.contains(actor); }

    public boolean all(Collection<UUID> roster, int minimum) {
        return roster.size() >= minimum && confirmed.containsAll(roster);
    }

    public int count() { return confirmed.size(); }

    public void clear() { confirmed.clear(); }
}
