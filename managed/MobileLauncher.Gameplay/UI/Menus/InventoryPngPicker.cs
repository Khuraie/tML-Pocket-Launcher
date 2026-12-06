using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading.Tasks;

namespace MobileJoystick;

internal static class InventoryPngPicker
{
	[DllImport("main", EntryPoint = "tml_pocket_bridge_pick_inventory_png")]
	private static extern int PickPng([Out] byte[] buffer, int capacity);

	internal static Task<string> Pick() => Task.Run(() => {
		var buffer = new byte[128 * 1024];
		int size = PickPng(buffer, buffer.Length);
		return size switch {
			0 => null,
			-2 => throw new InvalidDataException("PNG exceeds 128 KiB."),
			< 0 => throw new IOException("Cannot read the selected document."),
			_ => "data:image/png;base64," + Convert.ToBase64String(buffer, 0, size)
		};
	});
}
