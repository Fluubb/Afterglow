package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;

public final class GlslLexer {
    public enum Kind { IDENT, NUMBER, PUNCT, SPACE, COMMENT, DIRECTIVE }

    public record Token(Kind kind, String text) {}

    private GlslLexer() {}

    public static List<Token> lex(String src) {
        List<Token> out = new ArrayList<>();
        int i = 0;
        int n = src.length();
        boolean lineStart = true;
        while (i < n) {
            int start = i;
            char c = src.charAt(i);
            char next = i + 1 < n ? src.charAt(i + 1) : '\0';
            Kind kind;
            if (Character.isWhitespace(c)) {
                while (i < n && Character.isWhitespace(src.charAt(i))) {
                    if (src.charAt(i) == '\n') {
                        lineStart = true;
                    }
                    i++;
                }
                out.add(new Token(Kind.SPACE, src.substring(start, i)));
                continue;
            } else if (c == '/' && next == '/') {
                while (i < n && src.charAt(i) != '\n') {
                    i++;
                }
                kind = Kind.COMMENT;
            } else if (c == '/' && next == '*') {
                int end = src.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                out.add(new Token(Kind.COMMENT, src.substring(start, i)));
                continue;
            } else if (c == '#' && lineStart) {
                while (i < n && !(src.charAt(i) == '\n' && src.charAt(i - 1) != '\\')) {
                    i++;
                }
                kind = Kind.DIRECTIVE;
            } else if (Character.isLetter(c) || c == '_') {
                while (i < n && (Character.isLetterOrDigit(src.charAt(i)) || src.charAt(i) == '_')) {
                    i++;
                }
                kind = Kind.IDENT;
            } else if (Character.isDigit(c) || (c == '.' && Character.isDigit(next))) {
                while (i < n) {
                    char d = src.charAt(i);
                    boolean exponentSign = (d == '+' || d == '-') && i > start
                        && (src.charAt(i - 1) == 'e' || src.charAt(i - 1) == 'E');
                    if (!(Character.isLetterOrDigit(d) || d == '.' || exponentSign)) {
                        break;
                    }
                    i++;
                }
                kind = Kind.NUMBER;
            } else {
                i++;
                kind = Kind.PUNCT;
            }
            lineStart = false;
            out.add(new Token(kind, src.substring(start, i)));
        }
        return out;
    }

    public static String join(List<Token> tokens) {
        StringBuilder sb = new StringBuilder();
        for (Token t : tokens) {
            sb.append(t.text());
        }
        return sb.toString();
    }
}
