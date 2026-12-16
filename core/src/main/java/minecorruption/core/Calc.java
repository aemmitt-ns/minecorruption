package minecorruption.core;

import java.util.function.Function;

/**
 * A small integer calculator for the debugger's "calc" command.
 * <p>
 * Numbers are decimal, or hex with 0x, or binary with 0b, or a character in quotes.
 * Names (program labels, registers) stand for their values. Operators, loosest first:
 * {@code |  ^  &  << >>  + -  * / %}, then unary {@code - ~}, with brackets as usual.
 * Here ^ is exclusive-or, as in C and as in the "xor" instruction.
 */
public final class Calc {
    private final String text;
    private final Function<String, Integer> names;
    private int at;

    private Calc(String text, Function<String, Integer> names) {
        this.text = text;
        this.names = names;
    }

    /** Evaluates an expression. {@code names} resolves a name to its value, or returns null. */
    public static long evaluate(String expression, Function<String, Integer> names) {
        Calc c = new Calc(expression, names);
        long value = c.or();
        c.spaces();
        if (c.at < c.text.length()) throw new IllegalArgumentException("unexpected '" + c.text.charAt(c.at) + "'");
        return value;
    }

    /** The answer in every form that is useful when reading memory: decimal, hex, binary and text. */
    public static String describe(long value) {
        StringBuilder out = new StringBuilder("= ").append(value);
        long word = value & 0xFFFF;
        boolean fits = value >= -0x8000 && value <= 0xFFFF;
        out.append("   hex 0x").append(Long.toHexString(fits ? word : value & 0xFFFFFFFFL));
        if (value < 0 && fits) out.append(" (as a 16-bit number)");
        if (fits && word <= 0xFF) {
            out.append("   binary ").append(String.format("%8s", Long.toBinaryString(word)).replace(' ', '0'));
        }
        // as text: the bytes of the number, most significant first, if they are all printable
        if (value > 0) {
            StringBuilder chars = new StringBuilder();
            for (long v = value & 0xFFFFFFFFL; v != 0; v >>= 8) {
                long b = v & 0xFF;
                if (b < 0x20 || b >= 0x7F) {
                    chars = null;
                    break;
                }
                chars.insert(0, (char) b);
            }
            if (chars != null) out.append("   text '").append(chars).append("'");
        }
        return out.toString();
    }

    private void spaces() {
        while (at < text.length() && text.charAt(at) == ' ') at++;
    }

    private boolean take(String op) {
        spaces();
        if (!text.startsWith(op, at)) return false;
        at += op.length();
        return true;
    }

    private long or() {
        long v = xor();
        while (take("|")) v |= xor();
        return v;
    }

    private long xor() {
        long v = and();
        while (take("^")) v ^= and();
        return v;
    }

    private long and() {
        long v = shift();
        while (take("&")) v &= shift();
        return v;
    }

    private long shift() {
        long v = sum();
        while (true) {
            if (take("<<")) v <<= sum();
            else if (take(">>")) v >>= sum();
            else return v;
        }
    }

    private long sum() {
        long v = product();
        while (true) {
            if (take("+")) v += product();
            else if (take("-")) v -= product();
            else return v;
        }
    }

    private long product() {
        long v = unary();
        while (true) {
            if (take("*")) {
                v *= unary();
            } else if (take("/") || take("%")) {
                boolean divide = text.charAt(at - 1) == '/';
                long d = unary();
                if (d == 0) throw new IllegalArgumentException("division by zero");
                v = divide ? v / d : v % d;
            } else {
                return v;
            }
        }
    }

    private long unary() {
        if (take("-")) return -unary();
        if (take("~")) return ~unary();
        if (take("(")) {
            long v = or();
            if (!take(")")) throw new IllegalArgumentException("missing )");
            return v;
        }
        spaces();
        if (at >= text.length()) throw new IllegalArgumentException("something is missing at the end");
        if (text.charAt(at) == '\'') {
            if (at + 2 >= text.length() || text.charAt(at + 2) != '\'') throw new IllegalArgumentException("a character looks like 'a'");
            at += 3;
            return text.charAt(at - 2);
        }
        int start = at;
        while (at < text.length() && (Character.isLetterOrDigit(text.charAt(at)) || text.charAt(at) == '_' || text.charAt(at) == '.')) at++;
        String word = text.substring(start, at);
        if (word.isEmpty()) throw new IllegalArgumentException("unexpected '" + text.charAt(at) + "'");
        String lower = word.toLowerCase(java.util.Locale.ROOT);
        try {
            if (lower.startsWith("0x")) return Long.parseLong(lower.substring(2), 16);
            if (lower.startsWith("0b")) return Long.parseLong(lower.substring(2), 2);
            if (Character.isDigit(lower.charAt(0)) && lower.chars().allMatch(Character::isDigit)) return Long.parseLong(lower);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("bad number " + word);
        }
        Integer named = names.apply(word);
        if (named != null) return named;
        if (lower.matches("[0-9a-f]+")) throw new IllegalArgumentException(word + ": write hex numbers as 0x" + lower);
        throw new IllegalArgumentException("unknown name " + word);
    }
}
