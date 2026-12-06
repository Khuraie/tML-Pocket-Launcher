using System;
using Microsoft.Xna.Framework;

namespace MobileJoystick;

internal readonly struct MobileMenuLayout
{
	public readonly float Scale;
	public readonly Rectangle Panel;
	public readonly bool Settings;

	public MobileMenuLayout(int width, int height, bool settings, int pauseRows = 6, bool editing = false, bool editorTools = false)
	{
		Settings = settings;
		float reference = Math.Min(MobileUiScale.Pixels(width, height), Math.Min(width, height) / 560f);
		if (editorTools) {
			Scale = reference;
			int w = (int)(536 * Scale), h = (int)(480 * Scale);
			Panel = new Rectangle((width - w) / 2, (height - h) / 2 + (int)(10 * Scale), w, h);
			return;
		}

		int panelWidth = settings ? 536 : 336;
		int panelHeight = settings ? 480 : 20 + 60 * Math.Clamp(pauseRows, 6, 8);
		int titleOverhang = settings ? 28 : 0;
		float maxScreenFraction = settings ? .92f : .75f;
		float maxScale = maxScreenFraction * Math.Min(width / (float)panelWidth, height / (float)(panelHeight + titleOverhang));
		float progress = MobileUiScale.MaximumProgress(MobileUiScale.HudRatio);
		float scale = MathHelper.Lerp(Math.Min(reference, maxScale), maxScale, progress);
		var region = settings ? MobileInterfaceRegion.SettingsMenu : MobileInterfaceRegion.PauseMenu;
		var profile = MobileTitleEditor.Draft ?? MobileMenuSystem.InterfaceLayoutDraft ?? MobileJoystickConfig.Instance?.InterfaceLayout;
		var entry = editing || profile?.Has(region) != true ? null : profile.Get(region);
		Scale = Math.Min(maxScale, scale * (entry?.Scale ?? 1f));
		int wPixels = (int)(panelWidth * Scale), hPixels = (int)(panelHeight * Scale);
		int titlePixels = (int)(titleOverhang * Scale);
		int groupHeight = hPixels + titlePixels;
		int x = (int)MathF.Round((entry?.CenterX ?? .5f) * width - wPixels * .5f);
		int y = (int)MathF.Round((entry?.CenterY ?? .5f) * height - groupHeight * .5f);
		int verticalMargin = settings ? (int)(height * (1f - maxScreenFraction) / 2f) : 0;
		Panel = new Rectangle(Math.Clamp(x, 0, width - wPixels),
			Math.Clamp(y, verticalMargin, height - verticalMargin - groupHeight) + titlePixels, wPixels, hPixels);
	}

	internal MobileMenuLayout(MobileMenuLayout original, float scale)
	{
		Panel = original.Panel;
		Settings = original.Settings;
		Scale = scale;
	}

	public Rectangle At(float x, float y, float width, float height) => new(
		Panel.X + (int)(x * Scale), Panel.Y + (int)(y * Scale),
		Math.Max(1, (int)(width * Scale)), Math.Max(1, (int)(height * Scale)));
	public Rectangle Title => At(Settings ? 113 : 34, -28, Settings ? 310 : 260, 44);
	public Rectangle VisibleBounds => Settings ? Rectangle.Union(Panel, Title) : Panel;
	public Rectangle DropdownPanel(int choices, out float rowStep)
	{
		rowStep = Math.Min(44f, (480f - 64f) / Math.Max(1, choices));
		float height = 64f + choices * rowStep;
		return At(113, (480f - height) / 2f, 310, height);
	}
	public Rectangle Tab(int index) => At(20 + index * 62, 24, 62, 46);
	public Rectangle Viewport => At(12, 84, 512, 326);
	public Rectangle Row(int index, float scroll) => At(12, 84 + index * 52 - scroll, 502, 46);
	public Rectangle Back => At(12, 426, 174, 42);
	public Rectangle PauseButton(int index) => At(12, 12 + index * 60, 312, 54);
}
