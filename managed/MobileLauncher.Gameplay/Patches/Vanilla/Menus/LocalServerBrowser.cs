using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Net.Sockets;

namespace MobileJoystick;

// Netplay.BroadcastThread advertises Terraria worlds on UDP 8888 once a second.
internal sealed class LocalServerBrowser : IDisposable
{
	internal sealed record Room(IPEndPoint Endpoint, string World, string Host, ushort Width,
		bool Crimson, int Mode, byte Capacity, byte Players, bool HardMode, long LastSeen);

	private readonly List<Room> rooms = new();
	private readonly byte[] buffer = new byte[2048];
	private Socket listener;
	private long nextAttempt;
	internal IReadOnlyList<Room> Rooms => rooms;

	internal void Update()
	{
		long now = Environment.TickCount64;
		for (int i = rooms.Count - 1; i >= 0; i--)
			if (now - rooms[i].LastSeen > 6000) rooms.RemoveAt(i);
		if (listener == null && now < nextAttempt) return;
		try {
			if (listener == null) {
				listener = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
				listener.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
				listener.Bind(new IPEndPoint(IPAddress.Any, 8888));
				listener.Blocking = false;
			}
			for (int i = 0; i < 8 && listener.Poll(0, SelectMode.SelectRead); i++) {
				EndPoint source = new IPEndPoint(IPAddress.Any, 0);
				int length = listener.ReceiveFrom(buffer, ref source);
				if (length == buffer.Length) continue;
				var room = Parse(buffer, length, ((IPEndPoint)source).Address, now);
				if (room == null) continue;
				int index = rooms.FindIndex(r => r.Endpoint.Equals(room.Endpoint));
				if (index >= 0) rooms[index] = room;
				else if (rooms.Count < 64) rooms.Add(room);
			}
		} catch (SocketException ex) when (ex.SocketErrorCode is SocketError.WouldBlock or SocketError.MessageSize) {
			// No complete datagram to consume on this frame.
		} catch (SocketException) {
			listener?.Dispose();
			listener = null;
			nextAttempt = now + 5000;
		}
	}

	private static Room Parse(byte[] bytes, int length, IPAddress source, long now)
	{
		try {
			using var stream = new MemoryStream(bytes, 0, length, false);
			using var reader = new BinaryReader(stream);
			if (reader.ReadInt32() != 1010) return null;
			int port = reader.ReadInt32();
			if (port is < 1 or > 65535) return null;
			string world = reader.ReadString(), host = reader.ReadString();
			if (world.Length is 0 or > 255 || host.Length > 255 ||
				Array.Exists(world.ToCharArray(), char.IsControl) || Array.Exists(host.ToCharArray(), char.IsControl)) return null;
			return new Room(new IPEndPoint(source, port), world, host, reader.ReadUInt16(), reader.ReadBoolean(),
				reader.ReadInt32(), reader.ReadByte(), reader.ReadByte(), reader.ReadBoolean(), now);
		} catch (Exception e) when (e is IOException or FormatException) { return null; }
	}

	public void Dispose()
	{
		listener?.Dispose();
		listener = null;
		nextAttempt = 0;
		rooms.Clear();
	}
}
