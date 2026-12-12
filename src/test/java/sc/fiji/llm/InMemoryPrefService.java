/*-
 * #%L
 * Fiji software for LLM integration.
 * %%
 * Copyright (C) 2025 - 2026 Fiji developers.
 * %%
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * 
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 * 
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 * #L%
 */
package sc.fiji.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.scijava.prefs.AbstractPrefService;
import org.scijava.prefs.PrefService;

/**
 * In-memory {@link PrefService} for tests so unit and integration tests never
 * read or mutate host {@code java.util.prefs.Preferences}.
 */
public final class InMemoryPrefService extends AbstractPrefService {

	private final Map<String, Map<String, String>> values =
		new ConcurrentHashMap<>();
	private final Map<String, Map<String, Map<String, String>>> maps =
		new ConcurrentHashMap<>();
	private final Map<String, Map<String, List<String>>> lists =
		new ConcurrentHashMap<>();

	@Override
	public String get(final Class<?> c, final String name,
		final String defaultValue)
	{
		final Map<String, String> scope = values.get(scopeKey(c));
		if (scope == null) return defaultValue;
		final String value = scope.get(name);
		return value == null ? defaultValue : value;
	}

	@Override
	public boolean getBoolean(final Class<?> c, final String name,
		final boolean defaultValue)
	{
		final String value = get(c, name, null);
		return value == null ? defaultValue : Boolean.parseBoolean(value);
	}

	@Override
	public double getDouble(final Class<?> c, final String name,
		final double defaultValue)
	{
		final String value = get(c, name, null);
		return value == null ? defaultValue : Double.parseDouble(value);
	}

	@Override
	public float getFloat(final Class<?> c, final String name,
		final float defaultValue)
	{
		final String value = get(c, name, null);
		return value == null ? defaultValue : Float.parseFloat(value);
	}

	@Override
	public int getInt(final Class<?> c, final String name,
		final int defaultValue)
	{
		final String value = get(c, name, null);
		return value == null ? defaultValue : Integer.parseInt(value);
	}

	@Override
	public long getLong(final Class<?> c, final String name,
		final long defaultValue)
	{
		final String value = get(c, name, null);
		return value == null ? defaultValue : Long.parseLong(value);
	}

	@Override
	public Map<String, String> getMap(final Class<?> c, final String name) {
		return getMap(scopeKey(c), name);
	}

	@Override
	public Map<String, String> getMap(final Class<?> c) {
		final Map<String, String> scope = values.get(scopeKey(c));
		return scope == null ? Collections.emptyMap() : new LinkedHashMap<>(scope);
	}

	@Override
	public Map<String, String> getMap(final String key, final String name) {
		final Map<String, Map<String, String>> scoped = maps.get(key);
		if (scoped == null) return Collections.emptyMap();
		final Map<String, String> found = scoped.get(name);
		return found == null ? Collections.emptyMap() : new LinkedHashMap<>(found);
	}

	@Override
	public List<String> getList(final Class<?> c, final String name) {
		return getList(scopeKey(c), name);
	}

	@Override
	public List<String> getList(final Class<?> c) {
		return getList(scopeKey(c), "");
	}

	@Override
	public List<String> getList(final String key, final String name) {
		final Map<String, List<String>> scoped = lists.get(key);
		if (scoped == null) return Collections.emptyList();
		final List<String> found = scoped.get(name);
		return found == null ? Collections.emptyList() : new ArrayList<>(found);
	}

	@Override
	public Iterable<String> getIterable(final Class<?> c, final String name) {
		return getList(c, name);
	}

	@Override
	public void put(final Class<?> c, final String name, final String value) {
		if (value == null) {
			remove(c, name);
			return;
		}
		values.computeIfAbsent(scopeKey(c), k -> new ConcurrentHashMap<>()).put(
			name, value);
	}

	@Override
	public void put(final Class<?> c, final String name, final boolean value) {
		put(c, name, Boolean.toString(value));
	}

	@Override
	public void put(final Class<?> c, final String name, final double value) {
		put(c, name, Double.toString(value));
	}

	@Override
	public void put(final Class<?> c, final String name, final float value) {
		put(c, name, Float.toString(value));
	}

	@Override
	public void put(final Class<?> c, final String name, final int value) {
		put(c, name, Integer.toString(value));
	}

	@Override
	public void put(final Class<?> c, final String name, final long value) {
		put(c, name, Long.toString(value));
	}

	@Override
	public void put(final Class<?> c, final String name,
		final Map<String, String> value)
	{
		putMap(scopeKey(c), value, name);
	}

	@Override
	public void put(final Class<?> c, final String name,
		final Iterable<String> value)
	{
		final List<String> copy = new ArrayList<>();
		if (value != null) {
			value.forEach(copy::add);
		}
		putList(scopeKey(c), copy, name);
	}

	@Override
	public void putMap(final Class<?> c, final Map<String, String> map) {
		final Map<String, String> scope = values.computeIfAbsent(scopeKey(c),
			k -> new ConcurrentHashMap<>());
		scope.putAll(map);
	}

	@Override
	public void putMap(final String key, final Map<String, String> map) {
		putMap(key, map, "");
	}

	@Override
	public void putMap(final String key, final Map<String, String> map,
		final String name)
	{
		maps.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(name,
			new LinkedHashMap<>(map));
	}

	@Override
	public void putList(final Class<?> c, final List<String> list) {
		putList(scopeKey(c), list, "");
	}

	@Override
	public void putList(final String key, final List<String> list) {
		putList(key, list, "");
	}

	@Override
	public void putList(final String key, final List<String> list,
		final String name)
	{
		lists.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(name,
			new ArrayList<>(list));
	}

	@Override
	public void remove(final Class<?> c, final String name) {
		remove(scopeKey(c), name);
	}

	@Override
	public void remove(final String key, final String name) {
		final Map<String, String> scope = values.get(key);
		if (scope != null) scope.remove(name);
		final Map<String, Map<String, String>> mapScope = maps.get(key);
		if (mapScope != null) mapScope.remove(name);
		final Map<String, List<String>> listScope = lists.get(key);
		if (listScope != null) listScope.remove(name);
	}

	@Override
	public void clear(final Class<?> c) {
		final String key = scopeKey(c);
		values.remove(key);
		maps.remove(key);
		lists.remove(key);
	}

	@Override
	public void clear(final Class<?> c, final String name) {
		remove(c, name);
	}

	@Override
	public void clear(final String key, final String name) {
		remove(key, name);
	}

	@Override
	public void clearAll() {
		values.clear();
		maps.clear();
		lists.clear();
	}

	private static String scopeKey(final Class<?> c) {
		return c == null ? "" : c.getName();
	}
}
