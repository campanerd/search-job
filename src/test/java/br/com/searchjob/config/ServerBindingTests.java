package br.com.searchjob.config;

import java.io.IOException;
import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.datasource.url=jdbc:sqlite::memory:")
class ServerBindingTests {

	@Autowired
	private Environment environment;

	@LocalServerPort
	private int port;

	@Test
	void configuresServerAddressAsLoopback() {
		assertThat(this.environment.getProperty("server.address")).isEqualTo("127.0.0.1");
	}

	@Test
	void acceptsConnectionsOnLoopback() throws IOException {
		try (Socket socket = new Socket()) {
			socket.connect(new InetSocketAddress("127.0.0.1", this.port), 2000);
			assertThat(socket.isConnected()).isTrue();
		}
	}

	@Test
	void refusesConnectionsOnTheNetworkAddress() throws IOException {
		InetAddress networkAddress = findNetworkIpv4Address();
		assumeTrue(networkAddress != null, "this machine has no non-loopback IPv4 address");
		assertThatThrownBy(() -> {
			try (Socket socket = new Socket()) {
				socket.connect(new InetSocketAddress(networkAddress, this.port), 5000);
			}
		}).isInstanceOf(ConnectException.class);
	}

	private static InetAddress findNetworkIpv4Address() throws IOException {
		for (NetworkInterface networkInterface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
			if (!networkInterface.isUp() || networkInterface.isLoopback()) {
				continue;
			}
			for (InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
				if (address instanceof Inet4Address && !address.isLinkLocalAddress()) {
					return address;
				}
			}
		}
		return null;
	}

}
