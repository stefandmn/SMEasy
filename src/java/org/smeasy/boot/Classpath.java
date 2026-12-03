package org.smeasy.boot;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free Software Foundation;
 * either version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License for more details.
 */

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Class path built at run time from folders and files, as the boot class path of
 * <a href="https://github.com/stefandmn/AREasy">AREasy</a>: a folder brings the jar and zip files it holds, directly
 * or in its sub-folders; a file is added as it is. Each component is added once, in the order given (inside a folder:
 * in name order).
 */
public final class Classpath
{
	private final List<Path> components = new ArrayList<>();

	/**
	 * Add the jar and zip files of a folder and of all its sub-folders; a missing folder adds nothing.
	 *
	 * @param folder folder
	 * @return number of files added
	 */
	public int addTree(Path folder)
	{
		if (!Files.isDirectory(folder)) return 0;

		List<Path> jars = new ArrayList<>();
		try (Stream<Path> files = Files.walk(folder))
		{
			files.filter(Files::isRegularFile).filter(Classpath::isArchive).forEach(jars::add);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot read " + folder + ": " + e.getMessage(), e);
		}

		Collections.sort(jars);

		int added = 0;
		for (Path jar : jars)
		{
			if (add(jar)) added++;
		}

		return added;
	}

	/**
	 * Add a component: a folder (itself, for classes and resources, and the jar and zip files it holds directly) or a
	 * file; a missing component adds nothing.
	 *
	 * @param component folder or file
	 * @return <code>true</code> if something was added
	 */
	public boolean addComponent(Path component)
	{
		if (Files.isRegularFile(component)) return add(component);
		if (!Files.isDirectory(component)) return false;

		boolean added = add(component);
		List<Path> jars = new ArrayList<>();

		try (Stream<Path> files = Files.list(component))
		{
			files.filter(Files::isRegularFile).filter(Classpath::isArchive).forEach(jars::add);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Cannot read " + component + ": " + e.getMessage(), e);
		}

		Collections.sort(jars);
		for (Path jar : jars) added |= add(jar);

		return added;
	}

	/**
	 * Get the components, in the order they were added.
	 *
	 * @return components
	 */
	public List<Path> components()
	{
		return Collections.unmodifiableList(components);
	}

	/**
	 * Create the class loader of this class path.
	 *
	 * @param parent parent class loader
	 * @return class loader
	 */
	public ClassLoader loader(ClassLoader parent)
	{
		URL[] urls = new URL[components.size()];

		for (int i = 0; i < urls.length; i++)
		{
			try
			{
				urls[i] = components.get(i).toUri().toURL();
			}
			catch (MalformedURLException e)
			{
				throw new IllegalStateException("Invalid class path component " + components.get(i), e);
			}
		}
		return new URLClassLoader("smeasy", urls, parent);
	}

	private boolean add(Path component)
	{
		Path normalized = component.toAbsolutePath().normalize();
		if (components.contains(normalized)) return false;

		components.add(normalized);
		return true;
	}

	private static boolean isArchive(Path file)
	{
		String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
		return name.endsWith(".jar") || name.endsWith(".zip");
	}
}
