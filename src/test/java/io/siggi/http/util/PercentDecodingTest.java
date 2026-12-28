package io.siggi.http.util;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * %XY takes exactly two hex digits: a sign is not part of the escape.
 */
class PercentDecodingTest {

	@Test
	void queryStringDecodesHexEscapes() {
		Map<String, String> map = Util.parseQueryString("a=%41%62%2b&b=%e2%82%AC");
		assertEquals("Ab+", map.get("a"));
		assertEquals("€", map.get("b"));
	}

	@Test
	void queryStringLeavesSignedEscapesAlone() {
		Map<String, String> map = Util.parseQueryString("a=%+a&b=%-1&c=%zz&d=%4");
		assertEquals("% a", map.get("a"));
		assertEquals("%-1", map.get("b"));
		assertEquals("%zz", map.get("c"));
		assertEquals("%4", map.get("d"));
	}

	@Test
	void urldecodeDecodesHexEscapes() {
		assertEquals("A b+", Util.urldecode("%41+b%2B", true));
	}

	@Test
	void urldecodeLeavesSignedEscapesAlone() {
		assertEquals("% a", Util.urldecode("%+a", true));
		assertEquals("%+a", Util.urldecode("%+a", false));
		assertEquals("%-1", Util.urldecode("%-1", true));
		assertEquals("%4", Util.urldecode("%4", true));
	}

	@Test
	void hexToBytesRejectsSigns() {
		assertArrayEquals(new byte[]{(byte) 0xff, 0x0a}, Util.hexToBytes("ff0A"));
		assertThrows(IllegalArgumentException.class, () -> Util.hexToBytes("-1"));
		assertThrows(IllegalArgumentException.class, () -> Util.hexToBytes("+a"));
	}
}
