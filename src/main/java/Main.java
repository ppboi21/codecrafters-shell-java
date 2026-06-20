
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
                    if (target.equals("echo") || target.equals("exit") || target.equals("type")) {
                        System.out.println(target + " is a shell builtin");
                    } else {
                        System.out.println(target + ": not found");
                    }
                } else {
                    System.out.println(name + ": not found");
                }
                continue;
            }

            System.out.println(name + ": not found");
        }
    }
}
