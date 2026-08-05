package com.aitdc.controller.capability;

import java.util.List;

public final class CapabilityApiInfo {

    private final Integer id;
    private final String method;
    private final String pattern;
    private final String description;
    private final List<String> operations;

    public CapabilityApiInfo(Integer id, String method, String pattern, String description, List<String> operations) {
        this.id = id;
        this.method = method;
        this.pattern = pattern;
        this.description = description;
        this.operations = operations;
    }

    public Integer getId() {
        return id;
    }

    public String getMethod() {
        return method;
    }

    public String getPattern() {
        return pattern;
    }

    public String getDescription() {
        return description;
    }

    public List<String> getOperations() {
        return operations;
    }
}
