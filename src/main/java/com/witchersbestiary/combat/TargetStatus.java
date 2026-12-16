package com.witchersbestiary.combat;

/** Upper 16 bits are stun ticks, then venom capacity and current charges. */
public interface TargetStatus {
    int wb$status();
}
