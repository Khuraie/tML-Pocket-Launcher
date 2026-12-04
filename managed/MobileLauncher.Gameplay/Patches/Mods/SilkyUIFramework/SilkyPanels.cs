using System;
using System.Collections;
using System.Collections.Generic;
using System.Linq.Expressions;
using System.Reflection;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.ModLoader;
using Terraria.UI;

namespace MobileJoystick;

public sealed partial class MobileExternalUiSystem
{
	private static List<(object Ui, float Scale, string Name)> visibleSilkyPanels = new(), drawingSilkyPanels = new();
	private static Type silkyLayerType, silkyChildrenOwnerType, silkyBoundsOwnerType;
	private static Func<object, Vector2, object> silkyGetElement;
	private static Func<object, object> silkyUi, silkyRoot;
	private static Func<object, bool> silkyEnabled, silkyInteractable, silkyIgnoresMouse, silkyDisablesMouse;
	private static Func<object, IEnumerable> silkyChildren;
	private static Func<object, Vector4> silkyBoundsRect;

	private static Func<object, Vector4> CompileBoundsRectGetter(FieldInfo boundsField, PropertyInfo px, PropertyInfo py, PropertyInfo pw, PropertyInfo ph)
	{
		if (boundsField?.DeclaringType == null || boundsField.IsStatic || px == null || py == null || pw == null || ph == null) return null;
		MethodInfo gx = px.GetGetMethod(true), gy = py.GetGetMethod(true), gw = pw.GetGetMethod(true), gh = ph.GetGetMethod(true);
		if (gx == null || gy == null || gw == null || gh == null
			|| gx.IsStatic || gy.IsStatic || gw.IsStatic || gh.IsStatic
			|| gx.GetParameters().Length != 0 || gy.GetParameters().Length != 0 || gw.GetParameters().Length != 0 || gh.GetParameters().Length != 0
			|| gx.ReturnType == typeof(void) || gy.ReturnType == typeof(void) || gw.ReturnType == typeof(void) || gh.ReturnType == typeof(void))
			return null;
		ConstructorInfo vec4Ctor = typeof(Vector4).GetConstructor(new[] { typeof(float), typeof(float), typeof(float), typeof(float) });
		if (vec4Ctor == null) return null;
		try {
			ParameterExpression target = Expression.Parameter(typeof(object), "target");
			ParameterExpression boxVar = Expression.Variable(boundsField.FieldType, "box");
			Expression assignBox = Expression.Assign(boxVar, Expression.Field(Expression.Convert(target, boundsField.DeclaringType), boundsField));
			Expression x = Expression.Convert(Expression.Call(boxVar, gx), typeof(float));
			Expression y = Expression.Convert(Expression.Call(boxVar, gy), typeof(float));
			Expression w = Expression.Convert(Expression.Call(boxVar, gw), typeof(float));
			Expression h = Expression.Convert(Expression.Call(boxVar, gh), typeof(float));
			Expression rect = Expression.New(vec4Ctor, x, y, w, h);
			if (!boundsField.FieldType.IsValueType)
				rect = Expression.Condition(
					Expression.Equal(boxVar, Expression.Constant(null, boundsField.FieldType)),
					Expression.Default(typeof(Vector4)),
					rect);
			Expression body = Expression.Block(new[] { boxVar }, assignBox, rect);
			return Expression.Lambda<Func<object, Vector4>>(body, target).Compile();
		} catch {
			return null;
		}
	}

	private static void FindSilkyBounds(Type rootType)
	{
		PropertyInfo childrenProp = rootType?.GetProperty("ElementsInOrder", Flags);
		silkyChildrenOwnerType = childrenProp?.DeclaringType;
		silkyChildren = CompilePropertyGetter<IEnumerable>(childrenProp);
		silkyIgnoresMouse = CompilePropertyGetter<bool>(rootType?.GetProperty("IgnoreMouseInteraction"));
		silkyDisablesMouse = CompilePropertyGetter<bool>(rootType?.GetProperty("DisableMouseInteraction"));
		FieldInfo boundsField = rootType?.GetField("Bounds");
		silkyBoundsOwnerType = boundsField?.DeclaringType;
		Type boundsType = boundsField?.FieldType;
		silkyBoundsRect = CompileBoundsRectGetter(
			boundsField,
			boundsType?.GetProperty("X"),
			boundsType?.GetProperty("Y"),
			boundsType?.GetProperty("Width"),
			boundsType?.GetProperty("Height"));
	}

	private static void FindSilkyPanels()
	{
		if (ModLoader.TryGetMod("SilkyUIFramework", out Mod silky)) {
			silkyLayerType = silky.Code.GetType("SilkyUIFramework.SilkyUILayer");
			PropertyInfo uiProp = silkyLayerType?.GetProperty("SilkyUI", BindingFlags.NonPublic | BindingFlags.Instance);
			silkyUi = CompilePropertyGetter<object>(uiProp);
			PropertyInfo rootProp = uiProp?.PropertyType.GetProperty("RootNode");
			silkyRoot = CompilePropertyGetter<object>(rootProp);
			Type rootType = rootProp?.PropertyType;
			FindSilkyBounds(rootType);
			silkyEnabled = CompilePropertyGetter<bool>(rootType?.GetProperty("Enabled"));
			silkyInteractable = CompilePropertyGetter<bool>(rootType?.GetProperty("IsInteractable"));
			// The framework's public HitTest also changes Terraria's global zoom.
			silkyGetElement = CompileOneArgMethod<Vector2, object>(rootType?.GetMethod("GetElementAt", [typeof(Vector2)]));
		}
	}

	private static void UnloadSilkyPanels()
	{
		silkyLayerType = null;
		silkyGetElement = null;
		silkyUi = silkyRoot = null;
		silkyEnabled = silkyInteractable = null;
		FindSilkyBounds(null);
	}

	private static void RecordSilkyLayer(GameInterfaceLayer layer)
	{
		if (drawingUiLayer != null && silkyLayerType?.IsInstanceOfType(layer) == true && silkyUi?.Invoke(layer) is object ui)
			drawingSilkyPanels.Add((ui, Main.UIScale, layer.Name));
	}

	private static void CollectSilkyBounds(List<ExternalUiBounds> result, Rectangle screen)
	{
		foreach (var (ui, scale, name) in drawingSilkyPanels) {
			object root = silkyRoot?.Invoke(ui);
			if (root != null && silkyEnabled?.Invoke(root) == true && silkyInteractable?.Invoke(root) == true)
				CollectSilkyChildren(result, root, name, scale, screen);
		}
	}

	private static void CollectSilkyChildren(List<ExternalUiBounds> result, object root, string name, float scale, Rectangle screen)
	{
		if (silkyChildrenOwnerType?.IsInstanceOfType(root) != true || silkyChildren?.Invoke(root) is not IEnumerable children)
			return;
		foreach (object child in children) {
			if (child == null || silkyDisablesMouse?.Invoke(child) == true
				|| silkyBoundsRect == null || silkyBoundsOwnerType?.IsInstanceOfType(child) != true)
				continue;
			Vector4 box = silkyBoundsRect(child);
			Rectangle bounds = ScreenBounds(box.X, box.Y, box.Z, box.W, scale);
			if (CoversViewport(bounds, screen) || silkyIgnoresMouse?.Invoke(child) == true)
				CollectSilkyChildren(result, child, name, scale, screen);
			else AddBounds(result, name, bounds, screen);
		}
	}

	private static bool HitsSilkyPanel(List<(object Ui, float Scale, string Name)> panels, Vector2 point)
	{
		foreach (var (ui, scale, _) in panels) {
			object root = silkyRoot?.Invoke(ui);
			if (root != null && silkyEnabled?.Invoke(root) == true && silkyInteractable?.Invoke(root) == true
				&& silkyGetElement?.Invoke(root, point / scale) is object hit && !ReferenceEquals(root, hit)) {
				if (silkyIgnoresMouse?.Invoke(hit) == true || silkyDisablesMouse?.Invoke(hit) == true) continue;
				if (silkyBoundsRect != null && silkyBoundsOwnerType?.IsInstanceOfType(hit) == true) {
					Vector4 box = silkyBoundsRect(hit);
					if (CoversViewport(ScreenBounds(box.X, box.Y, box.Z, box.W, scale), new Rectangle(0, 0,
						Terraria.GameInput.PlayerInput.RealScreenWidth, Terraria.GameInput.PlayerInput.RealScreenHeight))) continue;
				}
				return true;
			}
		}
		return false;
	}
}
