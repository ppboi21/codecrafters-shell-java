
import java.io.File;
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

            String[] parts = trimmed.split("\\s+");
            String name = parts[0];

            if (name.equals("exit")) {
                break;
            }

            if (name.equals("echo")) {
                if (parts.length > 1) {
                    StringBuilder output = new StringBuilder();
                    for (int i = 1; i < parts.length; i++) {
                        if (i > 1) {
                            output.append(' ');
                        }
                        output.append(parts[i]);
                    }
                    System.out.println(output);
                } else {
                    System.out.println();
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
                            System.out.println(target + " is " + pathResult);
                        } else {
                            System.out.println(target + ": not found");
                        }
                    }
                } else {
                    System.out.println(name + ": not found");
                }
                continue;
            }

            System.out.println(name + ": not found");
        }
    }

    private static boolean isBuiltin(String command) {
        return command.equals("echo") || command.equals("exit") || command.equals("type");
    }

    private static String findExecutableInPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return null;
        }

        String[] paths = pathEnv.split(File.pathSeparator);
        for (String dir : paths) {
            if (dir == null || dir.isEmpty()) {
                continue;
            }
            File candidate = new File(dir, command);
            if (candidate.isFile() && candidate.canExecute()) {
                return candidate.getPath();
            }
        }

        return null;
    }
}
