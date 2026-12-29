using System.Globalization;
using System.Text;

namespace Solar.Core;

/// <summary>Tiny safe arithmetic evaluator used by the offline answers (no code execution).</summary>
public static class MathEval
{
    public static bool TryEvaluate(string expression, out double value)
    {
        value = 0;
        try
        {
            var tokens = Tokenize(expression);
            if (tokens.Count == 0) return false;
            var output = new List<string>();
            var ops = new Stack<string>();
            foreach (var t in tokens)
            {
                if (double.TryParse(t, NumberStyles.Float, CultureInfo.InvariantCulture, out _))
                {
                    output.Add(t);
                }
                else if (t == "(") ops.Push(t);
                else if (t == ")")
                {
                    while (ops.Count > 0 && ops.Peek() != "(") output.Add(ops.Pop());
                    if (ops.Count == 0) return false;
                    ops.Pop();
                    if (ops.Count > 0 && IsFunction(ops.Peek())) output.Add(ops.Pop());
                }
                else if (IsFunction(t))
                {
                    ops.Push(t);
                }
                else if (IsOperator(t))
                {
                    while (ops.Count > 0 && IsOperator(ops.Peek()) && Precedence(ops.Peek()) >= Precedence(t))
                        output.Add(ops.Pop());
                    ops.Push(t);
                }
                else
                {
                    return false;
                }
            }
            while (ops.Count > 0)
            {
                var op = ops.Pop();
                if (op == "(" || op == ")") return false;
                output.Add(op);
            }

            var stack = new Stack<double>();
            foreach (var tok in output)
            {
                if (double.TryParse(tok, NumberStyles.Float, CultureInfo.InvariantCulture, out var num)) { stack.Push(num); continue; }
                if (IsFunction(tok))
                {
                    if (stack.Count < 1) return false;
                    var a = stack.Pop();
                    stack.Push(tok switch
                    {
                        "sqrt" => Math.Sqrt(a),
                        "abs" => Math.Abs(a),
                        "sin" => Math.Sin(a),
                        "cos" => Math.Cos(a),
                        "tan" => Math.Tan(a),
                        "log" => Math.Log10(a),
                        _ => double.NaN,
                    });
                    continue;
                }
                if (stack.Count < 2) return false;
                var b = stack.Pop();
                var left = stack.Pop();
                stack.Push(tok switch
                {
                    "+" => left + b,
                    "-" => left - b,
                    "*" => left * b,
                    "/" => b == 0 ? double.NaN : left / b,
                    "%" => left % b,
                    "^" => Math.Pow(left, b),
                    _ => double.NaN,
                });
            }
            if (stack.Count != 1 || double.IsNaN(stack.Peek()) || double.IsInfinity(stack.Peek())) return false;
            value = stack.Peek();
            return true;
        }
        catch (Exception)
        {
            return false;
        }
    }

    private static List<string> Tokenize(string s)
    {
        var list = new List<string>();
        int i = 0;
        while (i < s.Length)
        {
            char c = s[i];
            if (char.IsWhiteSpace(c)) { i++; continue; }
            if (char.IsDigit(c) || c == '.')
            {
                var sb = new StringBuilder();
                while (i < s.Length && (char.IsDigit(s[i]) || s[i] == '.')) { sb.Append(s[i]); i++; }
                list.Add(sb.ToString());
                continue;
            }
            if (char.IsLetter(c))
            {
                var sb = new StringBuilder();
                while (i < s.Length && char.IsLetter(s[i])) { sb.Append(s[i]); i++; }
                var word = sb.ToString().ToLowerInvariant();
                if (word == "pi") list.Add(Math.PI.ToString(CultureInfo.InvariantCulture));
                else if (word == "e") list.Add(Math.E.ToString(CultureInfo.InvariantCulture));
                else list.Add(word);
                continue;
            }
            if ("+-*/%^()".Contains(c)) { list.Add(c.ToString()); i++; continue; }
            return new List<string>();
        }
        return list;
    }

    private static bool IsFunction(string s) => s is "sqrt" or "abs" or "sin" or "cos" or "tan" or "log";
    private static bool IsOperator(string s) => s is "+" or "-" or "*" or "/" or "%" or "^";
    private static int Precedence(string op) => op is "+" or "-" ? 1 : op is "*" or "/" or "%" ? 2 : op == "^" ? 3 : 0;
}
