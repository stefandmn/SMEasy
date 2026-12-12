package org.smeasy.core.api.config;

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

import java.nio.file.Path;
import java.util.List;

/**
 * TLS configuration. The server is trusted by the trust store, or by the certificate authorities of the JVM when
 * there is none, and in both cases also by the trust certificates given in memory (e.g. the self-signed certificate
 * of one instance), without a file.
 *
 * @param trustStore         trust store file, <code>null</code> for the JVM default
 * @param trustStorePassword trust store password
 * @param protocols          enabled protocols (e.g. <code>TLSv1.3</code>), empty for the JVM default
 * @param trustCertificates  certificates trusted besides the trust store or the JVM default, PEM (one or more
 *                           <code>BEGIN CERTIFICATE</code> blocks), <code>null</code> for none
 */
public record TlsConfig(Path trustStore, String trustStorePassword, List<String> protocols, String trustCertificates)
{
	/**
	 * Validates the components and applies defaults.
	 *
	 * @param trustStore         trust store file, <code>null</code> for the JVM default
	 * @param trustStorePassword trust store password
	 * @param protocols          enabled protocols (e.g. <code>TLSv1.3</code>), empty for the JVM default
	 * @param trustCertificates  certificates trusted besides the trust store or the JVM default, PEM, <code>null</code>
	 *                           for none
	 */
	public TlsConfig
	{
		protocols = protocols != null ? List.copyOf(protocols) : List.of();
		trustCertificates = trustCertificates != null && !trustCertificates.trim().isEmpty() ? trustCertificates : null;
	}

	/**
	 * Create a TLS configuration without trust certificates.
	 *
	 * @param trustStore         trust store file, <code>null</code> for the JVM default
	 * @param trustStorePassword trust store password
	 * @param protocols          enabled protocols (e.g. <code>TLSv1.3</code>), empty for the JVM default
	 */
	public TlsConfig(Path trustStore, String trustStorePassword, List<String> protocols)
	{
		this(trustStore, trustStorePassword, protocols, null);
	}

	/**
	 * Get a textual representation, with the password masked.
	 *
	 * @return description
	 */
	@Override
	public String toString()
	{
		return "TlsConfig [trustStore=" + trustStore + ", trustStorePassword=" + AuthConfig.mask(trustStorePassword)
				+ ", protocols=" + protocols + ", trustCertificates=" + (trustCertificates != null ? "set" : "none") + "]";
	}
}
