package com.harness.cli;

public interface SlashCommand {
    String name();
    String description();
    CommandResult call(String args);
}
