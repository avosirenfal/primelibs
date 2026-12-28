package prime.colour

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/*
 * A colour as it is kept and written: eight bits each of sRGB's red, green and blue, and no opacity. What has an
 * opacity keeps it beside its colour.
 */

/** A colour, opaque: red, green and blue, each 0 to 255. Written `#rrggbb`. */
@Serializable(with = RgbSerializer::class)
@JvmInline
value class Rgb(
	/** The three in one number, 0xRRGGBB. */
	val packed: Int,
) {
	/** Each brought within 0 to 255. */
	constructor(red: Int, green: Int, blue: Int) : this(
		(
			red.coerceIn(
				0,
				255,
			) shl 16
		) or (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255),
	)

	val red: Int get() = (packed shr 16) and 0xff
	val green: Int get() = (packed shr 8) and 0xff
	val blue: Int get() = packed and 0xff

	val hex: String get() = "#%06x".format(packed and 0xffffff)

	companion object {
		/** `#rrggbb` or `rrggbb` as a colour; null where it is neither. */
		fun read(text: String): Rgb? =
			text
				.trim()
				.removePrefix("#")
				// Six digits and no sign, which a number read in sixteens would take for one of them.
				.takeIf { it.length == 6 && it.none { sign -> sign in "+-" } }
				?.toIntOrNull(16)
				?.let(::Rgb)

		/** A colour written in the program. Fails loudly where it is not one. */
		fun of(hex: String): Rgb = requireNotNull(read(hex)) { "$hex is not a colour" }
	}
}

internal object RgbSerializer : KSerializer<Rgb> {
	override val descriptor =
		PrimitiveSerialDescriptor("prime.colour.Rgb", PrimitiveKind.STRING)

	override fun serialize(encoder: Encoder, value: Rgb) = encoder.encodeString(value.hex)

	override fun deserialize(decoder: Decoder): Rgb =
		decoder.decodeString().let {
			Rgb.read(it)
				?: throw SerializationException("$it is not a colour")
		}
}
