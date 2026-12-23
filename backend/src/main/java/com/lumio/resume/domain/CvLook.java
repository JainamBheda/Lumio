package com.lumio.resume.domain;

/** How a CV is printed. It changes spacing, alignment and one color, never a word of what the CV says. */
public record CvLook(Layout layout, Accent accent) {

	/** The plain look a CV for one listing uses. */
	public static final CvLook PLAIN = new CvLook(Layout.CLASSIC, Accent.BLACK);

	public enum Layout {
		/** Name on the left, a line under each heading. */
		CLASSIC(50, 10, 1.35f, false, false),
		/** Name in the middle, headings on a tinted band. */
		CENTERED(46, 9.5f, 1.35f, true, true),
		/** Smaller text and margins, to fit more on a page. */
		COMPACT(36, 9, 1.25f, false, false);

		final float margin;
		final float text;
		final float leading;
		final boolean centered;
		final boolean banded;

		Layout(float margin, float text, float leading, boolean centered, boolean banded) {
			this.margin = margin;
			this.text = text;
			this.leading = leading;
			this.centered = centered;
			this.banded = banded;
		}
	}

	/** The color of the name and headings. Each is dark enough to read on white, on its tint and in a grey printout. */
	public enum Accent {
		BLACK(0x000000), BLUE(0x1F4E79), GREEN(0x1E5B3A), MAROON(0x7A1F2B);

		final int rgb;

		Accent(int rgb) {
			this.rgb = rgb;
		}

		/** The accent mixed with white, for the band behind a heading. */
		int tint() {
			int mixed = 0;
			for (int shift = 16; shift >= 0; shift -= 8) {
				int channel = rgb >> shift & 0xFF;
				mixed |= Math.round(channel + (255 - channel) * 0.88f) << shift;
			}
			return mixed;
		}

		static String hex(int color) {
			return String.format("%06X", color);
		}
	}
}
