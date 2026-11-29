package com.isp.credit.service;

/** Who did it: the signed-in user, or the system (scheduler, event consumer). */
public record Actor(String id, String name) {
    public static final Actor SYSTEM = new Actor("system", "System");
}
