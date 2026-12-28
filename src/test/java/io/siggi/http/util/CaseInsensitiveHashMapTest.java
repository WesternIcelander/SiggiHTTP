package io.siggi.http.util;

import java.util.Collections;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaseInsensitiveHashMapTest {

	@Test
	void removeIgnoresCase() {
		CaseInsensitiveHashMap<Integer> map = new CaseInsensitiveHashMap<>();
		map.put("Content-Type", 1);
		assertEquals(1, map.remove("CONTENT-TYPE"));
		assertFalse(map.containsKey("content-type"));
		assertNull(map.get("Content-Type"));
		assertTrue(map.isEmpty());
	}

	@Test
	void removeOfAMissingKeyReturnsNull() {
		CaseInsensitiveHashMap<Integer> map = new CaseInsensitiveHashMap<>();
		map.put("a", 1);
		assertNull(map.remove("b"));
		assertNull(map.remove(42));
		assertEquals(1, map.size());
	}

	@Test
	void keyTakesTheNewCaseAfterRemove() {
		CaseInsensitiveHashMap<Integer> map = new CaseInsensitiveHashMap<>();
		map.put("Foo", 1);
		map.remove("foo");
		map.put("FOO", 2);
		assertEquals(Collections.singleton("FOO"), map.keySet());
		assertEquals(2, map.get("foo"));
	}
}
