/*
 * Copyright 2026 os890
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.os890.deltabook.docs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.puppycrawl.tools.checkstyle.Checker;
import com.puppycrawl.tools.checkstyle.ConfigurationLoader;
import com.puppycrawl.tools.checkstyle.JavaParser;
import com.puppycrawl.tools.checkstyle.PropertiesExpander;
import com.puppycrawl.tools.checkstyle.api.AuditEvent;
import com.puppycrawl.tools.checkstyle.api.AuditListener;
import com.puppycrawl.tools.checkstyle.api.CheckstyleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The listings of the README follow the rules of the code: every Java listing passes the project's Checkstyle
 * configuration ({@code checkstyle/checkstyle.xml}), every listing fits 120 columns without tabs or trailing
 * whitespace. A Java listing is checked as a file of its own when it is one (a class), else in a class body (members)
 * or in a method body (statements), whichever is Java; a listing that is none of them fails.
 */
class ReadmeListingsTest {

    private static final Path ROOT = Path.of(System.getProperty("deltabook.root", "..")).toAbsolutePath().normalize();

    private static final Pattern FENCE = Pattern.compile("^( *)```(\\w*)\\s*$");

    private static final Pattern TYPE = Pattern.compile("^(?:public |final |abstract )*(?:class|record|interface|enum)"
            + " (\\w+)", Pattern.MULTILINE);

    /** A listing of the README: its language, the README line of its first line, its lines (unindented). */
    private record Listing(String language, int line, List<String> lines) {}

    /** A Java listing as a file: the README line of the file's first line of the listing. */
    private record Checked(Listing listing, int offset) {}

    @Test
    void theJavaListingsFollowTheCheckstyleRules(@TempDir Path directory) throws Exception {
        List<String> header = Files.readAllLines(ROOT.resolve("checkstyle/java-header.txt"));
        Map<String, Checked> files = new HashMap<>();
        List<String> unparsable = new ArrayList<>();
        List<File> toCheck = new ArrayList<>();
        int index = 0;
        for (Listing listing : listings()) {
            if (!listing.language().equals("java")) {
                continue;
            }
            Path file = asJavaFile(listing, header, directory.resolve("listing-" + index++), files);
            if (file == null) {
                unparsable.add("README.md:" + listing.line() + ": no Java file, class body or method body");
            } else {
                toCheck.add(file.toFile());
            }
        }
        assertThat(unparsable).isEmpty();

        List<String> violations = new ArrayList<>();
        Checker checker = new Checker();
        Properties properties = new Properties();
        properties.setProperty("config_loc", ROOT.resolve("checkstyle").toString());
        checker.setModuleClassLoader(Checker.class.getClassLoader());
        checker.setLocaleLanguage("en");
        checker.setLocaleCountry("");
        checker.configure(ConfigurationLoader.loadConfiguration(
                ROOT.resolve("checkstyle/checkstyle.xml").toString(),
                new PropertiesExpander(properties),
                ConfigurationLoader.IgnoredModulesOptions.OMIT));
        checker.addListener(new Violations(files, violations));
        try {
            checker.process(toCheck);
        } finally {
            checker.destroy();
        }

        assertThat(violations).isEmpty();
    }

    @Test
    void everyListingFitsTheLineLength() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Listing listing : listings()) {
            for (int i = 0; i < listing.lines().size(); i++) {
                String line = listing.lines().get(i);
                String where = "README.md:" + (listing.line() + i) + ": ";
                if (line.length() > 120) {
                    violations.add(where + line.length() + " columns");
                }
                if (line.contains("\t")) {
                    violations.add(where + "a tab");
                }
                if (!line.isEmpty() && Character.isWhitespace(line.charAt(line.length() - 1))) {
                    violations.add(where + "trailing whitespace");
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    /** The listings of the README, with the indentation of their fence removed. */
    private static List<Listing> listings() throws IOException {
        List<String> lines = Files.readAllLines(ROOT.resolve("README.md"), StandardCharsets.UTF_8);
        List<Listing> listings = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher open = FENCE.matcher(lines.get(i));
            if (!open.matches()) {
                continue;
            }
            int indentation = open.group(1).length();
            List<String> content = new ArrayList<>();
            int start = i + 2;
            for (i++; i < lines.size() && !FENCE.matcher(lines.get(i)).matches(); i++) {
                String line = lines.get(i);
                content.add(line.length() >= indentation ? line.substring(indentation) : line.strip());
            }
            listings.add(new Listing(open.group(2), start, content));
        }
        return listings;
    }

    /**
     * The listing as a Java file with the license header: as it is, in a class body or in a method body, whichever is
     * Java; {@code null} for none.
     */
    private static Path asJavaFile(Listing listing, List<String> header, Path directory, Map<String, Checked> files)
            throws IOException {
        Files.createDirectories(directory);
        String body = String.join("\n", listing.lines());
        Matcher type = TYPE.matcher(body);
        List<List<String>> candidates = List.of(
                List.of(),
                List.of("class Listing {"),
                List.of("class Listing {", "    void listing() throws Exception {"));
        for (List<String> opening : candidates) {
            String name = opening.isEmpty() && type.find(0) ? type.group(1) : "Listing";
            List<String> text = new ArrayList<>(header);
            text.addAll(opening);
            text.addAll(listing.lines());
            for (int i = opening.size(); i > 0; i--) {
                text.add(i == 2 ? "    }" : "}");
            }
            Path file = directory.resolve(name + ".java");
            Files.write(file, text, StandardCharsets.UTF_8);
            try {
                JavaParser.parseFile(file.toFile(), JavaParser.Options.WITHOUT_COMMENTS);
                files.put(file.toFile().getAbsolutePath(), new Checked(listing, header.size() + opening.size()));
                return file;
            } catch (CheckstyleException notThisWay) {
                Files.delete(file);
            }
        }
        return null;
    }

    /** Collects the violations, at their README lines. */
    private record Violations(Map<String, Checked> files, List<String> violations) implements AuditListener {

        @Override
        public void addError(AuditEvent event) {
            Checked checked = files.get(new File(event.getFileName()).getAbsolutePath());
            int line = checked.listing().line() + event.getLine() - 1 - checked.offset();
            String check = event.getSourceName().substring(event.getSourceName().lastIndexOf('.') + 1);
            violations.add("README.md:" + line + ": " + event.getMessage() + " [" + check.replace("Check", "") + "]");
        }

        @Override
        public void addException(AuditEvent event, Throwable throwable) {
            violations.add(event.getFileName() + ": " + throwable);
        }

        @Override
        public void auditStarted(AuditEvent event) {}

        @Override
        public void auditFinished(AuditEvent event) {}

        @Override
        public void fileStarted(AuditEvent event) {}

        @Override
        public void fileFinished(AuditEvent event) {}
    }
}
