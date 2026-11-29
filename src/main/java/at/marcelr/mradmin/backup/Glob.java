package at.marcelr.mradmin.backup;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Exclusion patterns of a backup job, on paths relative to the server folder with "/" (e.g. {@code plugins/MRchunks/data.yml}).
 * <ul>
 *   <li>{@code *} any characters except "/", {@code ?} one character except "/", {@code **} any characters including "/"</li>
 *   <li>a pattern ending in "/" means the folder and everything in it ({@code logs/} = {@code logs/**})</li>
 *   <li>a pattern without "/" matches the file or folder name in any folder ({@code *.lck}, {@code session.lock})</li>
 * </ul>
 * Without Bukkit, so it can be tested on its own.
 */
public final class Glob {

    private final List<Pattern> patterns;

    public Glob(List<String> globs) {
        this.patterns = globs.stream().map(String::strip).filter(s -> !s.isEmpty()).map(Glob::compile).toList();
    }

    /** Whether the path (relative, with "/") or one of its parent folders matches a pattern. */
    public boolean matches(String path) {
        if (patterns.isEmpty()) {
            return false;
        }
        String p = path.replace('\\', '/');
        // a folder pattern also excludes everything inside: test the path and each of its parents
        for (int i = p.length(); i > 0; i = p.lastIndexOf('/', i - 1)) {
            String part = p.substring(0, i);
            for (Pattern pattern : patterns) {
                if (pattern.matcher(part).matches()) {
                    return true;
                }
            }
            if (i == 0) {
                break;
            }
        }
        return false;
    }

    static Pattern compile(String glob) {
        String g = glob.replace('\\', '/');
        while (g.startsWith("/") || g.startsWith("./")) {
            g = g.substring(g.startsWith("/") ? 1 : 2);
        }
        if (g.endsWith("/")) {
            g = g.substring(0, g.length() - 1);
        }
        boolean anywhere = !g.contains("/");
        StringBuilder regex = new StringBuilder(anywhere ? "(?:.*/)?" : "");
        for (int i = 0; i < g.length(); i++) {
            char c = g.charAt(i);
            if (c == '*') {
                if (i + 1 < g.length() && g.charAt(i + 1) == '*') {
                    if (i + 2 < g.length() && g.charAt(i + 2) == '/') {
                        regex.append("(?:.*/)?");
                        i += 2;
                    } else {
                        regex.append(".*");
                        i++;
                    }
                } else {
                    regex.append("[^/]*");
                }
            } else if (c == '?') {
                regex.append("[^/]");
            } else if ("\\.[]{}()+-^$|".indexOf(c) >= 0) {
                regex.append('\\').append(c);
            } else {
                regex.append(c);
            }
        }
        return Pattern.compile(regex.toString());
    }
}
