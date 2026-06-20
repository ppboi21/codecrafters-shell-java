
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

public class Main {
    private static class Job {
        int id;
        Process proc;
        String command;
        Job(int id, Process proc, String command) {
            this.id = id;
            this.proc = proc;
            this.command = command;
        }
    }
    private static Map<Integer, Job> jobs = new HashMap<>();
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            reapAndPrint(false);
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
            boolean stderrAppend = false;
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
                } else if ((parts[i].equals("2>>")) && i + 1 < parts.length) {
                    stderrRedirectFile = new File(parts[i + 1]);
                    stderrAppend = true;
                    skip[i] = true;
                    skip[i + 1] = true;
                    i++;
                } else if (parts[i].equals("2>") && i + 1 < parts.length) {
                    stderrRedirectFile = new File(parts[i + 1]);
                    stderrAppend = false;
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
            boolean background = false;
            if (parts.length > 0 && parts[parts.length - 1].equals("&")) {
                background = true;
                parts = Arrays.copyOf(parts, parts.length - 1);
            }
            if (stdoutRedirectFile != null) {
                new FileOutputStream(stdoutRedirectFile, stdoutAppend).close();
            }
            if (stderrRedirectFile != null) {
                new FileOutputStream(stderrRedirectFile, stderrAppend).close();
            }
            if (parts.length == 0) {
                continue;
            }
            String name = parts[0];

            if (name.equals("exit")) {
                break;
            }

            int pipeIndex = -1;
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].equals("|")) {
                    pipeIndex = i;
                    break;
                }
            }
            if (pipeIndex != -1) {
                if (pipeIndex == 0 || pipeIndex == parts.length - 1) {
                    printStdErr("syntax error: unexpected pipe", stderrRedirectFile, stderrAppend);
                    continue;
                }
                String[] leftParts = Arrays.copyOfRange(parts, 0, pipeIndex);
                String[] rightParts = Arrays.copyOfRange(parts, pipeIndex + 1, parts.length);
                boolean leftBuiltin = isBuiltin(leftParts[0]);
                boolean rightBuiltin = isBuiltin(rightParts[0]);
                String leftExec = leftBuiltin ? null : findExecutableInPath(leftParts[0]);
                String rightExec = rightBuiltin ? null : findExecutableInPath(rightParts[0]);
                if (!leftBuiltin && leftExec == null) {
                    printStdErr(leftParts[0] + ": not found", stderrRedirectFile, stderrAppend);
                    continue;
                }
                if (!rightBuiltin && rightExec == null) {
                    printStdErr(rightParts[0] + ": not found", stderrRedirectFile, stderrAppend);
                    continue;
                }

                try {
                    if (leftBuiltin && !rightBuiltin) {
                        ProcessBuilder rightBuilder = new ProcessBuilder(Arrays.asList(rightParts));
                        rightBuilder.directory(new File(System.getProperty("user.dir")));
                        rightBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
                        rightBuilder.redirectInput(ProcessBuilder.Redirect.PIPE);
                        rightBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        Process right = rightBuilder.start();

                        Thread leftThread = new Thread(() -> {
                            try {
                                runBuiltin(leftParts[0], leftParts, null, right.getOutputStream(), System.err);
                            } catch (Exception e) {
                            } finally {
                                try { right.getOutputStream().close(); } catch (Exception ex) {}
                            }
                        });
                        leftThread.start();

                        if (background) {
                            int jobId = jobs.isEmpty() ? 1 : Collections.max(jobs.keySet()) + 1;
                            jobs.put(jobId, new Job(jobId, right, trimmed));
                            System.out.println("[" + jobId + "] " + right.pid());
                            continue;
                        } else {
                            try { leftThread.join(); } catch (InterruptedException e) {}
                            right.waitFor();
                            continue;
                        }
                    } else if (!leftBuiltin && rightBuiltin) {
                        ProcessBuilder leftBuilder = new ProcessBuilder(Arrays.asList(leftParts));
                        leftBuilder.directory(new File(System.getProperty("user.dir")));
                        leftBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
                        leftBuilder.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        Process left = leftBuilder.start();

                        java.io.OutputStream outStream = System.out;
                        java.io.OutputStream errStream = System.err;
                        if (stdoutRedirectFile != null) {
                            outStream = new FileOutputStream(stdoutRedirectFile, stdoutAppend);
                        }
                        if (stderrRedirectFile != null) {
                            errStream = new FileOutputStream(stderrRedirectFile, stderrAppend);
                        }

                        runBuiltin(rightParts[0], rightParts, left.getInputStream(), outStream, errStream);

                        try { left.waitFor(); } catch (InterruptedException e) {}
                        if (outStream instanceof FileOutputStream) { try { outStream.close(); } catch (Exception ex) {} }
                        if (errStream instanceof FileOutputStream) { try { errStream.close(); } catch (Exception ex) {} }
                        continue;
                    } else if (leftBuiltin && rightBuiltin) {
                        java.io.PipedOutputStream pos = new java.io.PipedOutputStream();
                        java.io.PipedInputStream pis = new java.io.PipedInputStream(pos);
                        Thread leftThread = new Thread(() -> {
                            try {
                                runBuiltin(leftParts[0], leftParts, null, pos, System.err);
                            } catch (Exception e) {
                            } finally {
                                try { pos.close(); } catch (Exception ex) {}
                            }
                        });
                        leftThread.start();

                        java.io.OutputStream outStream = System.out;
                        java.io.OutputStream errStream = System.err;
                        if (stdoutRedirectFile != null) {
                            outStream = new FileOutputStream(stdoutRedirectFile, stdoutAppend);
                        }
                        if (stderrRedirectFile != null) {
                            errStream = new FileOutputStream(stderrRedirectFile, stderrAppend);
                        }

                        runBuiltin(rightParts[0], rightParts, pis, outStream, errStream);

                        try { leftThread.join(); } catch (InterruptedException e) {}
                        if (outStream instanceof FileOutputStream) { try { outStream.close(); } catch (Exception ex) {} }
                        if (errStream instanceof FileOutputStream) { try { errStream.close(); } catch (Exception ex) {} }
                        continue;
                    } else {
                        ProcessBuilder leftBuilder = new ProcessBuilder(Arrays.asList(leftParts));
                        leftBuilder.directory(new File(System.getProperty("user.dir")));
                        leftBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
                        leftBuilder.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        Process left = leftBuilder.start();

                        ProcessBuilder rightBuilder = new ProcessBuilder(Arrays.asList(rightParts));
                        rightBuilder.directory(new File(System.getProperty("user.dir")));
                        rightBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
                        rightBuilder.redirectInput(ProcessBuilder.Redirect.PIPE);
                        rightBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        Process right = rightBuilder.start();

                        Thread pipeThread = new Thread(() -> {
                            try (java.io.InputStream in = left.getInputStream(); java.io.OutputStream out = right.getOutputStream()) {
                                byte[] buf = new byte[8192];
                                int r;
                                while ((r = in.read(buf)) != -1) {
                                    out.write(buf, 0, r);
                                    out.flush();
                                }
                            } catch (Exception e) {
                            }
                        });
                        pipeThread.start();

                        if (background) {
                            int jobId = jobs.isEmpty() ? 1 : Collections.max(jobs.keySet()) + 1;
                            jobs.put(jobId, new Job(jobId, right, trimmed));
                            System.out.println("[" + jobId + "] " + right.pid());
                            continue;
                        } else {
                            left.waitFor();
                            try { pipeThread.join(); } catch (InterruptedException e) {}
                            right.waitFor();
                            continue;
                        }
                    }
                } catch (Exception e) {
                    printStdErr("pipeline error", stderrRedirectFile, stderrAppend);
                    continue;
                }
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

            if (name.equals("jobs")) {
                reapAndPrint(true);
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
                            printStdErr("cd: " + target + ": No such file or directory", stderrRedirectFile, stderrAppend);
                            continue;
                        }
                    } else if (target.startsWith("~/") || target.startsWith("~" + File.separator)) {
                        if (home != null && !home.isEmpty()) {
                            String sub = target.substring(2);
                            resolved = new File(home, sub);
                        } else {
                            printStdErr("cd: " + target + ": No such file or directory", stderrRedirectFile, stderrAppend);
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
                        System.setProperty("user.dir", canonical.getPath());
                    } else {
                        printStdErr("cd: " + target + ": No such file or directory", stderrRedirectFile, stderrAppend);
                    }
                } else {
                    printStdErr("cd: missing operand", stderrRedirectFile, stderrAppend);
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
                            printStdErr(target + ": not found", stderrRedirectFile, stderrAppend);
                        }
                    }
                } else {
                    printStdOut(name + ": not found", stdoutRedirectFile, stdoutAppend);
                }
                continue;
            }

            String executablePath = findExecutableInPath(name);
            if (executablePath != null) {
                Process proc = runExternalCommand(executablePath, parts, stdoutRedirectFile, stdoutAppend, stderrRedirectFile, stderrAppend);
                if (background) {
                    int jobId;
                    if (jobs.isEmpty()) {
                        jobId = 1;
                    } else {
                        int maxId = -1;
                        for (Integer id : jobs.keySet()) {
                            if (id > maxId) {
                                maxId = id;
                            }
                        }
                        jobId = maxId + 1;
                    }
                    jobs.put(jobId, new Job(jobId, proc, trimmed));
                    System.out.println("[" + jobId + "] " + proc.pid());
                    continue;
                } else {
                    proc.waitFor();
                    continue;
                }
            }

            printStdErr(name + ": not found", stderrRedirectFile, stderrAppend);
        }
    }

    private static boolean isBuiltin(String command) {
        return command.equals("echo") || command.equals("exit") || command.equals("type") || command.equals("pwd") || command.equals("cd") || command.equals("jobs");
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

    private static void printStdErr(String message, File stderrRedirectFile, boolean append) throws Exception {
        PrintStream err = System.err;
        if (stderrRedirectFile != null) {
            err = new PrintStream(new FileOutputStream(stderrRedirectFile, append));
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
                if (!inSingle && !inDouble) {
                    if (i + 1 < line.length()) {
                        cur.append(line.charAt(i + 1));
                        i++;
                        continue;
                    } else {
                        continue;
                    }
                }

                if (inDouble) {
                    if (i + 1 < line.length()) {
                        char next = line.charAt(i + 1);
                        if (next == '"' || next == '\\') {
                            cur.append(next);
                            i++;
                            continue;
                        } else {
                            cur.append('\\');
                            continue;
                        }
                    } else {
                        cur.append('\\');
                        continue;
                    }
                }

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

    private static Process runExternalCommand(String executablePath, String[] parts, File stdoutRedirectFile, boolean stdoutAppend, File stderrRedirectFile, boolean stderrAppend) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            command.add(parts[i]);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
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
            if (stderrAppend) {
                builder.redirectError(ProcessBuilder.Redirect.appendTo(stderrRedirectFile));
            } else {
                builder.redirectError(ProcessBuilder.Redirect.to(stderrRedirectFile));
            }
        } else {
            builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        Process process = builder.start();
        return process;
    }

    private static void reapAndPrint(boolean showAll) {
        reapAndPrint(System.out, showAll);
    }

    private static void reapAndPrint(PrintStream outStream, boolean showAll) {
        int maxId = -1;
        int secondMax = -1;
        for (Integer id : jobs.keySet()) {
            if (id > maxId) {
                secondMax = maxId;
                maxId = id;
            } else if (id > secondMax) {
                secondMax = id;
            }
        }
        List<Integer> toRemove = new ArrayList<>();
        List<Integer> ids = new ArrayList<>(jobs.keySet());
        Collections.sort(ids);
        for (Integer id : ids) {
            Job j = jobs.get(id);
            boolean running = j.proc.isAlive();
            if (!showAll && running) {
                continue;
            }
            String marker = " ";
            if (id == maxId) {
                marker = "+";
            } else if (id == secondMax) {
                marker = "-";
            }
            String status = running ? "Running" : "Done";
            String cmd = j.command;
            if (running) {
                if (!cmd.trim().endsWith("&")) {
                    cmd = cmd + " &";
                }
            } else {
                cmd = cmd.replaceFirst("\\s*&\\s*$", "");
            }
            outStream.printf("[%d]%s  %-24s %s%n", j.id, marker, status, cmd);
            if (!running) {
                toRemove.add(id);
            }
        }
        for (Integer id : toRemove) {
            jobs.remove(id);
        }
    }

    private static void runBuiltin(String name, String[] parts, java.io.InputStream in, java.io.OutputStream out, java.io.OutputStream err) throws Exception {
        PrintStream outPs = (out instanceof PrintStream) ? (PrintStream) out : new PrintStream(out, true);
        PrintStream errPs = (err instanceof PrintStream) ? (PrintStream) err : new PrintStream(err, true);
        if (name.equals("echo")) {
            if (parts.length > 1) {
                StringBuilder output = new StringBuilder();
                for (int i = 1; i < parts.length; i++) {
                    if (i > 1) {
                        output.append(' ');
                    }
                    output.append(parts[i]);
                }
                outPs.println(output);
            } else {
                outPs.println();
            }
            outPs.flush();
            return;
        }
        if (name.equals("type")) {
            if (parts.length > 1) {
                String target = parts[1];
                if (isBuiltin(target)) {
                    outPs.println(target + " is a shell builtin");
                } else {
                    String pathResult = findExecutableInPath(target);
                    if (pathResult != null) {
                        outPs.println(target + " is " + pathResult);
                    } else {
                        errPs.println(target + ": not found");
                    }
                }
            } else {
                outPs.println(name + ": not found");
            }
            outPs.flush();
            return;
        }
        if (name.equals("pwd")) {
            outPs.println(System.getProperty("user.dir"));
            outPs.flush();
            return;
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
                        errPs.println("cd: " + target + ": No such file or directory");
                        return;
                    }
                } else if (target.startsWith("~/") || target.startsWith("~" + File.separator)) {
                    if (home != null && !home.isEmpty()) {
                        String sub = target.substring(2);
                        resolved = new File(home, sub);
                    } else {
                        errPs.println("cd: " + target + ": No such file or directory");
                        return;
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
                    System.setProperty("user.dir", canonical.getPath());
                } else {
                    errPs.println("cd: " + target + ": No such file or directory");
                }
            } else {
                errPs.println("cd: missing operand");
            }
            return;
        }
        if (name.equals("jobs")) {
            reapAndPrint(outPs, true);
            return;
        }
    }
}
