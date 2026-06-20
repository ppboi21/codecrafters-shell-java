
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            System.out.flush();

            if (!scanner.hasNextLine()) {
                break;
            }

            String command = scanner.nextLine();
            String trimmed = command.trim();
            if (trimmed.isEmpty()) {
                continue;
            }

            String[] parts = parseArguments(trimmed);
            if (parts.length == 0) {
                continue;
            }

            File stdoutRedirectFile = null;
            boolean stdoutAppend = false;
            File stderrRedirectFile = null;
            boolean[] skip = new boolean[parts.length];
            for (int i = 0; i < parts.length; i++) {
                if (skip[i]) {
                    continue;
                }
                if ((parts[i].equals(">") || parts[i].equals("1>")) && i + 1 < parts.length) {
                    stdoutRedirectFile = new File(parts[i + 1]);
                    stdoutAppend = false;
                    skip[i] = true;
                    skip[i + 1] = true;
                    i++;
                } else if ((parts[i].equals(">>") || parts[i].equals("1>>")) && i + 1 < parts.length) {
                    stdoutRedirectFile = new File(parts[i + 1]);
                    stdoutAppend = true;
                    skip[i] = true;
                    skip[i + 1] = true;
                    i++;
                } else if (parts[i].equals("2>") && i + 1 < parts.length) {
                    stderrRedirectFile = new File(parts[i + 1]);
                    skip[i] = true;
                    skip[i + 1] = true;
                    i++;
                }
            }
            List<String> cleaned = new ArrayList<>();
            for (int i = 0; i < parts.length; i++) {
                if (!skip[i]) {
                    cleaned.add(parts[i]);
                }
            }
            parts = cleaned.toArray(new String[0]);
            if (stdoutRedirectFile != null) {
                new FileOutputStream(stdoutRedirectFile, stdoutAppend).close();
            }
            if (stderrRedirectFile != null) {
                new FileOutputStream(stderrRedirectFile).close();
            }
            if (parts.length == 0) {
                continue;
            }
            String name = parts[0];

            if (name.equals("exit")) {
                break;
            }

            if (name.equals("echo")) {
                PrintStream out = System.out;
                if (stdoutRedirectFile != null) {
                    out = new PrintStream(new FileOutputStream(stdoutRedirectFile, stdoutAppend));
                }
                try {
                    if (parts.length > 1) {
                        StringBuilder output = new StringBuilder();
                        for (int i = 1; i < parts.length; i++) {
                            if (i > 1) {
                                output.append(' ');
                            }
                            output.append(parts[i]);
                        }
                        out.println(output);
                    } else {
                        out.println();
                    }
                } finally {
                    if (stdoutRedirectFile != null) {
                        out.close();
                    }
                }
                continue;
            }

            if (name.equals("pwd")) {
                printStdOut(System.getProperty("user.dir"), stdoutRedirectFile, stdoutAppend);
                continue;
            }

            if (name.equals("cd")) {
                if (parts.length > 1) {
                    String target = parts[1];
                    String home = System.getenv("HOME");
                    File resolved = null;
                    if (target.equals("~")) {
                        if (home != null && !home.isEmpty()) {
                            resolved = new File(home);
                        } else {
                            printStdErr("cd: " + target + ": No such file or directory", stderrRedirectFile);
                            continue;
                        }
                    } else if (target.startsWith("~/") || target.startsWith("~" + File.separator)) {
                        if (home != null && !home.isEmpty()) {
                            String sub = target.substring(2);
                            resolved = new File(home, sub);
                        } else {
                            printStdErr("cd: " + target + ": No such file or directory", stderrRedirectFile);
                            continue;
                        }
                    } else {
                        File targetFile = new File(target);
                        if (targetFile.isAbsolute()) {
                            resolved = targetFile;
                        } else {
                            resolved = new File(System.getProperty("user.dir"), target);
                        }
                    }

                    File canonical = resolved.getCanonicalFile();
                    if (canonical.isDirectory()) {
                        // update the JVM's idea of the working directory
                        System.setProperty("user.dir", canonical.getPath());
                    } else {
                        printStdErr("cd: " + target + ": No such file or directory", stderrRedirectFile);
                    }
                } else {
                    printStdErr("cd: missing operand", stderrRedirectFile);
                }
                continue;
            }

            if (name.equals("type")) {
                if (parts.length > 1) {
                    String target = parts[1];
                    if (isBuiltin(target)) {
                        printStdOut(target + " is a shell builtin", stdoutRedirectFile, stdoutAppend);
                    } else {
                        String pathResult = findExecutableInPath(target);
                        if (pathResult != null) {
                            printStdOut(target + " is " + pathResult, stdoutRedirectFile, stdoutAppend);
                        } else {
                            printStdErr(target + ": not found", stderrRedirectFile);
                        }
                    }
                } else {
                    printStdOut(name + ": not found", stdoutRedirectFile, stdoutAppend);
                }
                continue;
            }

            String executablePath = findExecutableInPath(name);
            if (executablePath != null) {
                runExternalCommand(executablePath, parts, stdoutRedirectFile, stdoutAppend, stderrRedirectFile);
                continue;
            }

            printStdErr(name + ": not found", stderrRedirectFile);
        }
    }

    private static boolean isBuiltin(String command) {
        return command.equals("echo") || command.equals("exit") || command.equals("type") || command.equals("pwd") || command.equals("cd");
    }

    private static void printStdOut(String message, File stdoutRedirectFile, boolean append) throws Exception {
        PrintStream out = System.out;
        if (stdoutRedirectFile != null) {
            out = new PrintStream(new FileOutputStream(stdoutRedirectFile, append));
        }
        try {
            out.println(message);
        } finally {
            if (stdoutRedirectFile != null) {
                out.close();
            }
        }
    }

    private static void printStdErr(String message, File stderrRedirectFile) throws Exception {
        PrintStream err = System.err;
        if (stderrRedirectFile != null) {
            err = new PrintStream(new FileOutputStream(stderrRedirectFile));
        }
        try {
            err.println(message);
        } finally {
            if (stderrRedirectFile != null) {
                err.close();
            }
        }
    }

    private static String[] parseArguments(String line) {
        List<String> args = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (c == '\\') {
                // outside quotes: escape next char literally
                if (!inSingle && !inDouble) {
                    if (i + 1 < line.length()) {
                        cur.append(line.charAt(i + 1));
                        i++; // skip next char since we've consumed it
                        continue;
                    } else {
                        // trailing backslash - ignore it
                        continue;
                    }
                }

                // inside double quotes: only escape " and \\; otherwise backslash is literal
                if (inDouble) {
                    if (i + 1 < line.length()) {
                        char next = line.charAt(i + 1);
                        if (next == '"' || next == '\\') {
                            cur.append(next);
                            i++; // consume escaped char
                            continue;
                        } else {
                            // backslash is preserved literally
                            cur.append('\\');
                            continue;
                        }
                    } else {
                        // trailing backslash inside double quotes -> keep it
                        cur.append('\\');
                        continue;
                    }
                }

                // inside single quotes: backslash is literal
                if (inSingle) {
                    cur.append('\\');
                    continue;
                }
            }

            if (c == '\'') {
                if (!inDouble) {
                    inSingle = !inSingle;
                    continue;
                } else {
                    cur.append(c);
                    continue;
                }
            }
            if (c == '"') {
                if (!inSingle) {
                    inDouble = !inDouble;
                    continue;
                } else {
                    cur.append(c);
                    continue;
                }
            }

            if (Character.isWhitespace(c) && !inSingle && !inDouble) {
                if (cur.length() > 0) {
                    args.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) {
            args.add(cur.toString());
        }
        return args.toArray(new String[0]);
    }

    private static String findExecutableInPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return null;
        }

        boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
        String[] extensions = {""};
        if (isWindows) {
            String pathext = System.getenv("PATHEXT");
            if (pathext != null && !pathext.isEmpty()) {
                String[] extParts = pathext.split(";");
                extensions = new String[extParts.length + 1];
                extensions[0] = "";
                for (int i = 0; i < extParts.length; i++) {
                    extensions[i + 1] = extParts[i].toLowerCase();
                }
            }
        }

        String[] paths = pathEnv.split(File.pathSeparator);
        for (String dir : paths) {
            if (dir == null || dir.isEmpty()) {
                continue;
            }
            for (String ext : extensions) {
                File candidate = new File(dir, command + ext);
                if (candidate.isFile() && candidate.canExecute()) {
                    return candidate.getPath();
                }
            }
        }

        return null;
    }

    private static void runExternalCommand(String executablePath, String[] parts, File stdoutRedirectFile, boolean stdoutAppend, File stderrRedirectFile) throws Exception {
        List<String> command = new ArrayList<>();
        // Use the original program name as argv[0] so the child process sees the expected program name
        command.add(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            command.add(parts[i]);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        // Ensure external processes run in the shell's current working directory
        builder.directory(new File(System.getProperty("user.dir")));
        if (stdoutRedirectFile != null) {
            if (stdoutAppend) {
                builder.redirectOutput(ProcessBuilder.Redirect.appendTo(stdoutRedirectFile));
            } else {
                builder.redirectOutput(ProcessBuilder.Redirect.to(stdoutRedirectFile));
            }
        } else {
            builder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        }
        if (stderrRedirectFile != null) {
            builder.redirectError(ProcessBuilder.Redirect.to(stderrRedirectFile));
        } else {
            builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        Process process = builder.start();
        process.waitFor();
    }
}
