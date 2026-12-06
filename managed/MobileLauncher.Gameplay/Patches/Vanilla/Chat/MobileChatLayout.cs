using System;
using Microsoft.Xna.Framework;

namespace MobileJoystick;

internal readonly struct MobileChatLayout
{
	internal readonly float Scale;
	internal readonly float EmotesScale;
	internal readonly Rectangle Panel;
	internal readonly Rectangle History;
	internal float HistoryLineHeight => Math.Max(1f, Terraria.GameContent.FontAssets.MouseText.Value.LineSpacing * .85f * Scale);
	internal int VisibleHistoryLines => Math.Max(1, (int)(History.Height / HistoryLineHeight));
	internal readonly Rectangle Input;
	internal readonly Rectangle Emote;
	internal readonly Rectangle Send;
	internal readonly Rectangle EmotesPanel;
	internal readonly Rectangle EmotesTitle;
	internal readonly Rectangle EmotesClose;
	internal MobileChatLayout(int width, int height)
	{
		float s = Math.Min(width / 1280f, height / 576f);
		var layout = new MobileInventoryLayout(width, height, -1, MobileMenuSystem.InterfaceLayoutDraft);
		Rectangle chat = DefaultBounds(MobileInterfaceRegion.Chat, width, height);
		Rectangle emotes = DefaultBounds(MobileInterfaceRegion.Emotes, width, height);
		Panel = layout.Apply(MobileInterfaceRegion.Chat, chat);
		Scale = s * Panel.Width / chat.Width;
		Rectangle Relative(MobileInterfaceRegion region, Rectangle group, float x, float y, float w, float h)
			=> layout.Apply(region, new Rectangle(group.X + (int)(x * s), group.Y + (int)(y * s),
				Math.Max(1, (int)(w * s)), Math.Max(1, (int)(h * s))));
		History = Relative(MobileInterfaceRegion.Chat, chat, 10, 10, 344, 168);
		Input = Relative(MobileInterfaceRegion.Chat, chat, 10, 182, 270, 34);
		Send = Relative(MobileInterfaceRegion.Chat, chat, 282, 182, 46, 34);
		Emote = Relative(MobileInterfaceRegion.Chat, chat, 330, 182, 30, 34);
		EmotesPanel = Relative(MobileInterfaceRegion.Emotes, emotes, 0, 30, 580, 334);
		EmotesTitle = Relative(MobileInterfaceRegion.Emotes, emotes, 90, 0, 400, 48);
		EmotesClose = Relative(MobileInterfaceRegion.Emotes, emotes, 14, 302, 176, 46);
		EmotesScale = s * EmotesPanel.Width / emotes.Width;
	}

	internal static Rectangle DefaultBounds(MobileInterfaceRegion region, int width, int height)
	{
		float s = Math.Min(width / 1280f, height / 576f);
		return region == MobileInterfaceRegion.Chat
			? new Rectangle((int)(width - 434 * s), (int)(64 * s), Math.Max(1, (int)(364 * s)), Math.Max(1, (int)(220 * s)))
			: new Rectangle((int)(width / 2f - 290 * s), (int)(height / 2f - 150 * s), Math.Max(1, (int)(580 * s)), Math.Max(1, (int)(364 * s)));
	}

	internal Rectangle Category(int index) => new(EmotesPanel.Center.X + (int)((index - 3.5f) * 52 * EmotesScale),
		EmotesPanel.Y + (int)(26 * EmotesScale), (int)(52 * EmotesScale), (int)(48 * EmotesScale));
	internal Rectangle EmoteCell(int index) => new(EmotesPanel.X + (int)((18 + index % 10 * 54) * EmotesScale),
		EmotesPanel.Y + (int)((94 + index / 10 * 54) * EmotesScale), (int)(50 * EmotesScale), (int)(50 * EmotesScale));
}
