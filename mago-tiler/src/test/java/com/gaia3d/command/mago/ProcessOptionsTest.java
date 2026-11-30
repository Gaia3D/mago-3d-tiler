package com.gaia3d.command.mago;

import com.gaia3d.command.LoggingConfiguration;
import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.ParseException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class ProcessOptionsTest {

    @Test
    void optionNamesAreUnique() {
        Set<String> shortNames = new HashSet<>();
        Set<String> longNames = new HashSet<>();
        for (ProcessOptions option : ProcessOptions.values()) {
            assertTrue(shortNames.add(option.getShortName()), "duplicated short name: " + option.getShortName());
            assertTrue(longNames.add(option.getLongName()), "duplicated long name: " + option.getLongName());
        }
    }

    @Test
    void parsesHighDynamicRange() throws ParseException {
        DefaultParser parser = new DefaultParser();
        CommandLine shortForm = parser.parse(LoggingConfiguration.createOptions(), new String[]{"-pg", "-hdr"});
        assertTrue(shortForm.hasOption(ProcessOptions.HIGH_DYNAMIC_RANGE.getLongName()));

        CommandLine longForm = parser.parse(LoggingConfiguration.createOptions(), new String[]{"--photogrammetry", "--highDynamicRange"});
        assertTrue(longForm.hasOption(ProcessOptions.HIGH_DYNAMIC_RANGE.getLongName()));

        CommandLine without = parser.parse(LoggingConfiguration.createOptions(), new String[]{"-pg"});
        assertFalse(without.hasOption(ProcessOptions.HIGH_DYNAMIC_RANGE.getLongName()));
    }

    @Test
    void multiThreadCountIsNotDeprecated() {
        assertFalse(ProcessOptions.MULTI_THREAD_COUNT.getDescription().contains("[Deprecated]"));
    }
}
