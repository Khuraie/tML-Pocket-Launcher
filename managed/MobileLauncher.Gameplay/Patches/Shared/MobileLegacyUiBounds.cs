using System;
using System.Collections;
using System.Collections.Generic;
using System.Reflection;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.ModLoader;

namespace MobileJoystick;

public sealed partial class MobileExternalUiSystem
{
	private sealed class LegacyViewApi
	{
		internal string Layer;
		internal Func<object, Vector2> Position, Origin;
		internal Func<object, float> Width, Height;
		internal Func<object, bool> Visible, OverridesMouse, InParent;
		internal Func<object, IEnumerable> Children;
		internal Func<IEnumerable<object>> Roots;
	}
	private static readonly List<LegacyViewApi> legacyViews = new();
	private static List<ExternalUiBounds> drawingLegacyBounds = new(), visibleLegacyBounds = new();

	private static void FindLegacyViews()
	{
		legacyViews.Clear();
		RegisterHEROsModViews();
		RegisterCheatSheetViews();
	}

	private static void RegisterLegacyView(Mod mod, string typeName, string layer, Func<IEnumerable<object>> roots)
	{
		Type type = mod.Code.GetType(typeName);
		if (type == null) return;
		var api = new LegacyViewApi {
			Layer = layer,
			Roots = roots,
			Position = CompilePropertyGetter<Vector2>(type.GetProperty("DrawPosition")),
			Origin = CompilePropertyGetter<Vector2>(type.GetProperty("Origin")),
			Width = CompilePropertyGetter<float>(type.GetProperty("Width")),
			Height = CompilePropertyGetter<float>(type.GetProperty("Height")),
			Visible = CompilePropertyGetter<bool>(type.GetProperty("Visible")),
			OverridesMouse = CompilePropertyGetter<bool>(type.GetProperty("OverridesMouse")),
			Children = CompileFieldGetter<IEnumerable>(type.GetField("children")),
			InParent = CompileZeroArgMethod<bool>(type.GetMethod("InParent", Flags, null, Type.EmptyTypes, null))
		};
		if (api.Position != null && api.Origin != null && api.Width != null && api.Height != null
			&& api.Visible != null && api.OverridesMouse != null && api.Children != null) legacyViews.Add(api);
	}

	private static void RecordLegacyLayer(string name)
	{
		if (legacyViews.Count == 0) return;
		var screen = new Rectangle(0, 0, Terraria.GameInput.PlayerInput.RealScreenWidth, Terraria.GameInput.PlayerInput.RealScreenHeight);
		foreach (var api in legacyViews) {
			if (name != api.Layer) continue;
			foreach (object root in api.Roots()) if (root != null) CollectLegacyView(api, root, name, screen, 0);
		}
	}

	private static void CollectLegacyView(LegacyViewApi api, object view, string name, Rectangle screen, int depth)
	{
		if (depth > 32 || !api.Visible(view)) return;
		Vector2 position = api.Position(view) - api.Origin(view);
		float width = api.Width(view), height = api.Height(view);
		Rectangle bounds = ScreenBounds(position.X, position.Y, width, height, Main.UIScale);
		bool viewport = bounds.Left <= screen.Left + 2 && bounds.Top <= screen.Top + 2
			&& bounds.Right >= screen.Right - 2 && bounds.Bottom >= screen.Bottom - 2;
		if (api.OverridesMouse(view) && !viewport)
			AddBounds(drawingLegacyBounds, name, bounds, screen);
		if (api.Children(view) is not IEnumerable children) return;
		foreach (object child in children) {
			if (child == null || (api.InParent != null && !api.InParent(child))) continue;
			CollectLegacyView(api, child, name, screen, depth + 1);
		}
	}

	private static bool HitsLegacyView(Vector2 point)
	{
		foreach (var panel in drawingLegacyBounds) if (panel.Bounds.Contains(point.ToPoint())) return true;
		foreach (var panel in visibleLegacyBounds) if (panel.Bounds.Contains(point.ToPoint())) return true;
		return false;
	}
}
