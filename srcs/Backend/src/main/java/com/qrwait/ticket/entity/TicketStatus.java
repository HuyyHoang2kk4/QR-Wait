package com.qrwait.ticket.entity;

public enum TicketStatus {
    WAITING,
    CALLED,
    SERVING,
    COMPLETED,
    NO_SHOW,
    CANCELLED,
    EXPIRED;

    public boolean isActive() {
        return this == WAITING || this == CALLED || this == SERVING || this == NO_SHOW;
    }

    public boolean isTerminal() {
        return !isActive();
    }
}
