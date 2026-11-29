package com.isp.branch.service;

public record Actor(String id, String name) {
    public static final Actor SYSTEM = new Actor("system", "System");
}
