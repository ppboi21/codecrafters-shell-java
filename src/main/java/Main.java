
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
            // detect output redirection ( > or 1> )
            File redirectFile = null;
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].equals(">") || parts[i].equals("1>")) {
                    if (i + 1 < parts.length) {
                        redirectFile = new File(parts[i + 1]);
                        // remove redirection tokens from parts
                        List<String> tmp = new ArrayList<>();
                        for (int j = 0; j < parts.length; j++) {
                            if (j == i || j == i + 1) continue;
                            tmp.add(parts[j]);
                        }
                        parts = tmp.toArray(new String[0]);
                    }
                    break;
                }
            }

            String name = parts[0];

            if (name.equals("exit")) {
                break;
            }

            if (name.equals("echo")) {
                PrintStream out = System.out;
                if (redirectFile != null) {
                    out = new PrintStream(new FileOutputStream(redirectFile));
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
                    if (redirectFile != null) {
                        out.close();
                    }
                }
                continue;
            }

            if (name.equals("pwd")) {
                System.out.println(System.getProperty("user.dir"));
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
                            System.out.println("cd: " + target + ": No such file or directory");
                            continue;
                        }
                    } else if (target.startsWith("~/") || target.startsWith("~" + File.separator)) {
                        if (home != null && !home.isEmpty()) {
                            String sub = target.substring(2);
                            resolved = new File(home, sub);
                        } else {
                            System.out.println("cd: " + target + ": No such file or directory");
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
                        System.err.println("cd: " + target + ": No such file or directory");
                    }
                } else {
                    System.err.println("cd: missing operand");
                }
                continue;
            }

            if (name.equals("type")) {
                if (parts.length > 1) {
                    String target = parts[1];
                    if (isBuiltin(target)) {
                        System.out.println(target + " is a shell builtin");
                    } else {
                        String pathResult = findExecutableInPath(target);
                        if (pathResult != null) {
                            PrintStream out = System.out;
                            if (redirectFile != null) {
                                out = new PrintStream(new FileOutputStream(redirectFile));
                            }
                            try {
                                out.println(target + " is " + pathResult);
                            } finally {
                                if (redirectFile != null) out.close();
                            }
                        } else {
                            System.err.println(target + ": not found");
                        }
                    }
                } else {
                    System.out.println(name + ": not found");
                }
                continue;
            }

            String executablePath = findExecutableInPath(name);
            if (executablePath != null) {
                runExternalCommand(executablePath, parts, redirectFile);
                continue;
            }

            System.err.println(name + ": not found");
        }
    }

    private static boolean isBuiltin(String command) {
        return command.equals("echo") || command.equals("exit") || command.equals("type") || command.equals("pwd") || command.equals("cd");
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

    private static void runExternalCommand(String executablePath, String[] parts, File redirectFile) throws Exception {
        List<String> command = new ArrayList<>();
        // Use the original program name as argv[0] so the child process sees the expected program name
        command.add(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            command.add(parts[i]);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        // Ensure external processes run in the shell's current working directory
        builder.directory(new File(System.getProperty("user.dir")));
        // Redirect stdout to file if requested; always inherit stderr
        if (redirectFile != null) {
            builder.redirectOutput(ProcessBuilder.Redirect.to(redirectFile));
            builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        } else {
            builder.inheritIO();
        }
        Process process = builder.start();
        process.waitFor();
    }
}
