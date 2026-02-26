package com.example.datafaker;

import net.datafaker.Faker;
import net.datafaker.providers.base.AbstractProvider;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * Datafaker Explorer — CLI tool that, given one or more provider names, calls
 * every no-arg method on each provider and prints the result.
 *
 * Usage:
 *   java -jar datafaker-explorer-1.0.0.jar Aws Barcode Address
 *
 * Output format:
 *   Aws.region = eu-west-1
 *   # Aws.someMethod(String) => SKIPPED (requires arguments)
 *   # WARN Aws.brokenMethod => <error message>
 */
public class Main {

    // Types whose toString() gives a meaningful, human-readable value.
    private static final Set<Class<?>> SIMPLE_TYPES = Set.of(
            String.class,
            int.class,     Integer.class,
            long.class,    Long.class,
            double.class,  Double.class,
            float.class,   Float.class,
            boolean.class, Boolean.class,
            char.class,    Character.class,
            byte.class,    Byte.class,
            short.class,   Short.class
    );

    // Names of methods declared directly on AbstractProvider (used to guard against
    // edge cases where a subclass re-declares/overrides an infrastructure method).
    private static final Set<String> ABSTRACT_PROVIDER_METHOD_NAMES = collectAbstractProviderMethodNames();

    public static void main(String[] args) {
        if (args.length == 0) {
            System.err.println("Usage: java -jar datafaker-explorer-1.0.0.jar <Provider> [<Provider> ...]");
            System.err.println("Example: java -jar datafaker-explorer-1.0.0.jar Aws Barcode");
            System.exit(1);
        }

        Faker faker = new Faker();

        // Build a lookup: lowercase provider name -> provider-method on Faker
        Method[] fakerMethods = Faker.class.getMethods();
        // Sort so output order is deterministic when multiple providers are listed
        Arrays.sort(fakerMethods, Comparator.comparing(Method::getName));

        // Collect the lowercase names the user asked for, tracking which ones we matched
        Set<String> requestedLower = new HashSet<>();
        for (String arg : args) {
            requestedLower.add(arg.toLowerCase());
        }
        Set<String> matched = new HashSet<>();

        for (Method fakerMethod : fakerMethods) {
            if (fakerMethod.getParameterCount() != 0) {
                continue; // Provider-accessor methods on Faker are always no-arg
            }
            if (!Modifier.isPublic(fakerMethod.getModifiers())) {
                continue;
            }

            String lowerName = fakerMethod.getName().toLowerCase();
            if (!requestedLower.contains(lowerName)) {
                continue;
            }

            // Check the return type looks like a datafaker provider
            Class<?> returnType = fakerMethod.getReturnType();
            if (!isProviderType(returnType)) {
                continue;
            }

            matched.add(lowerName);

            // Use the method name capitalised as the display name for consistency
            String displayName = capitalize(fakerMethod.getName());

            Object provider;
            try {
                provider = fakerMethod.invoke(faker);
            } catch (Exception e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                System.out.printf("# WARN %s => could not instantiate provider: %s%n",
                        displayName, cause.getMessage());
                continue;
            }

            if (provider == null) {
                System.out.printf("# WARN %s => provider returned null%n", displayName);
                continue;
            }

            exploreProvider(displayName, provider);
        }

        // Report any provider names the user asked for that we couldn't find
        for (String arg : args) {
            if (!matched.contains(arg.toLowerCase())) {
                System.out.printf(
                        "# ERROR '%s' => no provider found on Faker with that name (check spelling)%n", arg);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Provider exploration
    // -------------------------------------------------------------------------

    private static void exploreProvider(String providerDisplayName, Object provider) {
        Class<?> providerClass = provider.getClass();

        // Gather all public methods, sorted alphabetically for readability
        Method[] methods = providerClass.getMethods();
        Arrays.sort(methods, Comparator.comparing(Method::getName)
                .thenComparing(m -> m.getParameterCount()));

        // Deduplicate overloads by name so we only print each logical method once when
        // we choose to skip-with-note; for no-arg variants we always call them.
        Set<String> skippedArgsAlreadyNoted = new TreeSet<>();

        for (Method method : methods) {
            if (!Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            // Skip infrastructure methods inherited from Object or AbstractProvider
            if (isInfrastructureMethod(method)) {
                continue;
            }

            if (method.getParameterCount() > 0) {
                // Only print the note once per method name
                if (skippedArgsAlreadyNoted.add(method.getName())) {
                    System.out.printf("# %s.%s => SKIPPED (requires arguments)%n",
                            providerDisplayName, method.getName());
                }
                continue;
            }

            // Only call methods that return a simple, printable value
            if (!SIMPLE_TYPES.contains(method.getReturnType())) {
                continue;
            }

            try {
                Object value = method.invoke(provider);
                System.out.printf("%s.%s = %s%n", providerDisplayName, method.getName(), value);
            } catch (Exception e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                System.out.printf("# WARN %s.%s => %s%n",
                        providerDisplayName, method.getName(),
                        cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName());
            }
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Returns true if the return type looks like a datafaker provider class
     * (i.e. it is or extends AbstractProvider, or lives in the datafaker package
     * hierarchy — covers any provider that might not directly extend AbstractProvider).
     */
    private static boolean isProviderType(Class<?> type) {
        if (type == null || type.isPrimitive() || type == String.class) {
            return false;
        }
        if (AbstractProvider.class.isAssignableFrom(type)) {
            return true;
        }
        // Fallback: accept anything in the datafaker package that isn't Faker itself
        String pkg = type.getPackageName();
        return pkg.startsWith("net.datafaker") && type != Faker.class;
    }

    /**
     * Returns true for methods we should never call: those from Object, and
     * infrastructure methods declared on AbstractProvider itself (faker(), resolve(), …).
     * <p>
     * We also guard by name in case a provider subclass happens to override an
     * infrastructure method and re-declares it, in which case getDeclaringClass()
     * would return the subclass rather than AbstractProvider.
     */
    private static boolean isInfrastructureMethod(Method method) {
        Class<?> declaring = method.getDeclaringClass();
        if (declaring == Object.class) {
            return true;
        }
        if (declaring == AbstractProvider.class) {
            return true;
        }
        // Guard: if a subclass re-declares a known infrastructure method name,
        // skip it if it returns Faker (the only infrastructure no-arg method that matters).
        return method.getParameterCount() == 0
                && method.getReturnType() == Faker.class
                && ABSTRACT_PROVIDER_METHOD_NAMES.contains(method.getName());
    }

    private static Set<String> collectAbstractProviderMethodNames() {
        Set<String> names = new HashSet<>();
        for (Method m : AbstractProvider.class.getDeclaredMethods()) {
            names.add(m.getName());
        }
        return names;
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
