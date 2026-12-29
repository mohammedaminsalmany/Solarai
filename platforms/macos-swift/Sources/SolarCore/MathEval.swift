// Solar for macOS 6.0.0 — Small recursive-descent arithmetic evaluator (offline calculator).
import Foundation

public enum MathEval {
    private enum Token: Equatable {
        case number(Double)
        case op(Character)
        case lparen
        case rparen
        case comma
        case ident(String)
    }

    public static func tryEvaluate(_ expression: String) -> Double? {
        guard let tokens = tokenize(expression), !tokens.isEmpty else { return nil }
        var parser = Parser(tokens: tokens)
        guard let value = parser.parseExpression(), parser.atEnd, value.isFinite else { return nil }
        return value
    }

    private static func tokenize(_ s: String) -> [Token]? {
        var out: [Token] = []
        var i = s.startIndex
        while i < s.endIndex {
            let c = s[i]
            if c.isWhitespace { i = s.index(after: i); continue }
            if c.isNumber || c == "." {
                var j = i
                var seenDot = false
                while j < s.endIndex, s[j].isNumber || (s[j] == "." && !seenDot) {
                    if s[j] == "." { seenDot = true }
                    j = s.index(after: j)
                }
                guard let v = Double(s[i..<j]) else { return nil }
                out.append(.number(v))
                i = j
                continue
            }
            if c.isLetter {
                var j = i
                while j < s.endIndex, s[j].isLetter { j = s.index(after: j) }
                out.append(.ident(String(s[i..<j]).lowercased()))
                i = j
                continue
            }
            switch c {
            case "+", "-", "*", "/", "%", "^": out.append(.op(c))
            case "(": out.append(.lparen)
            case ")": out.append(.rparen)
            case ",": out.append(.comma)
            case "×": out.append(.op("*"))
            case "÷": out.append(.op("/"))
            case "−": out.append(.op("-"))
            default: return nil
            }
            i = s.index(after: i)
        }
        return out
    }

    private struct Parser {
        let tokens: [Token]
        var pos = 0

        var atEnd: Bool { pos >= tokens.count }
        var peek: Token? { pos < tokens.count ? tokens[pos] : nil }

        mutating func consume() -> Token? {
            guard pos < tokens.count else { return nil }
            defer { pos += 1 }
            return tokens[pos]
        }

        mutating func parseExpression() -> Double? {
            guard var value = parseTerm() else { return nil }
            while let t = peek, case .op(let op) = t, op == "+" || op == "-" {
                _ = consume()
                guard let rhs = parseTerm() else { return nil }
                value = op == "+" ? value + rhs : value - rhs
            }
            return value
        }

        mutating func parseTerm() -> Double? {
            guard var value = parsePower() else { return nil }
            while let t = peek, case .op(let op) = t, op == "*" || op == "/" || op == "%" {
                _ = consume()
                guard let rhs = parsePower() else { return nil }
                switch op {
                case "*": value *= rhs
                case "/":
                    guard rhs != 0 else { return nil }
                    value /= rhs
                default:
                    guard rhs != 0 else { return nil }
                    value = value.truncatingRemainder(dividingBy: rhs)
                }
            }
            return value
        }

        mutating func parsePower() -> Double? {
            guard var base = parseUnary() else { return nil }
            if let t = peek, case .op(let op) = t, op == "^" {
                _ = consume()
                guard let exponent = parsePower() else { return nil }
                base = pow(base, exponent)
            }
            return base
        }

        mutating func parseUnary() -> Double? {
            if let t = peek, case .op(let op) = t, op == "-" {
                _ = consume()
                guard let v = parseUnary() else { return nil }
                return -v
            }
            if let t = peek, case .op(let op) = t, op == "+" {
                _ = consume()
                return parseUnary()
            }
            return parsePrimary()
        }

        mutating func parsePrimary() -> Double? {
            guard let t = consume() else { return nil }
            switch t {
            case .number(let v): return v
            case .lparen:
                guard let v = parseExpression(), let close = consume(), close == .rparen else { return nil }
                return v
            case .ident(let name):
                if peek == .lparen {
                    _ = consume()
                    var args: [Double] = []
                    if peek != .rparen {
                        repeat {
                            guard let a = parseExpression() else { return nil }
                            args.append(a)
                        } while peek == .comma && consume() != nil
                    }
                    guard consume() == .rparen else { return nil }
                    return applyFunction(name, args)
                }
                switch name {
                case "pi": return Double.pi
                case "e": return 2.718281828459045
                default: return nil
                }
            default: return nil
            }
        }

        func applyFunction(_ name: String, _ args: [Double]) -> Double? {
            guard let x = args.first else { return nil }
            switch name {
            case "sqrt":
                guard args.count == 1, x >= 0 else { return nil }
                return sqrt(x)
            case "abs": guard args.count == 1 else { return nil }; return abs(x)
            case "round": guard args.count == 1 else { return nil }; return x.rounded()
            case "floor": guard args.count == 1 else { return nil }; return floor(x)
            case "ceil": guard args.count == 1 else { return nil }; return ceil(x)
            case "sin": guard args.count == 1 else { return nil }; return sin(x)
            case "cos": guard args.count == 1 else { return nil }; return cos(x)
            case "tan": guard args.count == 1 else { return nil }; return tan(x)
            case "log": guard args.count == 1, x > 0 else { return nil }; return log10(x)
            case "ln": guard args.count == 1, x > 0 else { return nil }; return log(x)
            case "pow": guard args.count == 2 else { return nil }; return pow(x, args[1])
            case "min": return args.min()
            case "max": return args.max()
            default: return nil
            }
        }
    }
}
