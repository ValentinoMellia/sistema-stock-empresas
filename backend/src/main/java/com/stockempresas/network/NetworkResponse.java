package com.stockempresas.network;

record NetworkResponse(Long id, String name) {

	static NetworkResponse of(Network network) {
		return new NetworkResponse(network.id(), network.name());
	}

}
