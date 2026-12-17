#!/usr/bin/env python3
"""Sends commands to a Minecraft server's remote console and prints the replies.

    python3 tools/rcon.py PORT PASSWORD "command one" "command two" ...
"""
import socket
import struct
import sys


def packet(request_id, kind, body):
    payload = struct.pack("<ii", request_id, kind) + body.encode() + b"\x00\x00"
    return struct.pack("<i", len(payload)) + payload


def receive(sock):
    def exactly(n):
        data = b""
        while len(data) < n:
            chunk = sock.recv(n - len(data))
            if not chunk:
                raise ConnectionError("server closed the connection")
            data += chunk
        return data

    (length,) = struct.unpack("<i", exactly(4))
    data = exactly(length)
    request_id, kind = struct.unpack("<ii", data[:8])
    return request_id, data[8:-2].decode(errors="replace")


def main():
    port, password, commands = int(sys.argv[1]), sys.argv[2], sys.argv[3:]
    with socket.create_connection(("127.0.0.1", port), timeout=10) as sock:
        sock.sendall(packet(1, 3, password))
        request_id, _ = receive(sock)
        if request_id == -1:
            sys.exit("wrong remote console password")
        for number, command in enumerate(commands, start=2):
            sock.sendall(packet(number, 2, command))
            _, reply = receive(sock)
            print(reply)


if __name__ == "__main__":
    main()
