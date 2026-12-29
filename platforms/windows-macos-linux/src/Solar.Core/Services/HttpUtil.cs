using System.Net;
using System.Net.Sockets;

namespace Solar.Core.Services;

/// <summary>Shared HTTP defaults: IPv4-first connection attempts (some networks stall on IPv6) and short connect timeouts.</summary>
public static class HttpUtil
{
    public static SocketsHttpHandler CreateHandler(TimeSpan connectTimeout)
    {
        return new SocketsHttpHandler
        {
            ConnectTimeout = connectTimeout,
            PooledConnectionLifetime = TimeSpan.FromMinutes(5),
            ConnectCallback = async (context, ct) =>
            {
                var addresses = await Dns.GetHostAddressesAsync(context.DnsEndPoint.Host, ct);
                var ordered = addresses.Where(a => a.AddressFamily == AddressFamily.InterNetwork)
                    .Concat(addresses.Where(a => a.AddressFamily == AddressFamily.InterNetworkV6))
                    .ToList();
                Exception? last = null;
                foreach (var addr in ordered)
                {
                    var socket = new Socket(addr.AddressFamily, SocketType.Stream, ProtocolType.Tcp) { NoDelay = true };
                    try
                    {
                        using var attempt = CancellationTokenSource.CreateLinkedTokenSource(ct);
                        attempt.CancelAfter(connectTimeout);
                        await socket.ConnectAsync(new IPEndPoint(addr, context.DnsEndPoint.Port), attempt.Token);
                        return new NetworkStream(socket, ownsSocket: true);
                    }
                    catch (Exception ex)
                    {
                        last = ex;
                        socket.Dispose();
                    }
                }
                throw last ?? new IOException("No address could be reached for " + context.DnsEndPoint.Host);
            },
        };
    }

    public static HttpClient CreateClient(TimeSpan connectTimeout, TimeSpan requestTimeout)
    {
        var client = new HttpClient(CreateHandler(connectTimeout)) { Timeout = requestTimeout };
        client.DefaultRequestHeaders.UserAgent.ParseAdd("Solar-Desktop/3.0");
        return client;
    }
}
