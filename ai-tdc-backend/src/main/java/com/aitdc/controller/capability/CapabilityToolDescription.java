package com.aitdc.controller.capability;

public final class CapabilityToolDescription {

    private final String toolName;
    private final String description;
    private final String usageExample;
    private final String method;
    private final String pattern;
    private final String category;

    public CapabilityToolDescription(String toolName, String description, String usageExample,
                                     String method, String pattern, String category) {
        this.toolName = toolName;
        this.description = description;
        this.usageExample = usageExample;
        this.method = method;
        this.pattern = pattern;
        this.category = category;
    }

    public String getToolName() {
        return toolName;
    }

    public String getDescription() {
        return description;
    }

    public String getUsageExample() {
        return usageExample;
    }

    public String getMethod() {
        return method;
    }

    public String getPattern() {
        return pattern;
    }

    public String getCategory() {
        return category;
    }
}
