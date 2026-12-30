#!/usr/bin/env python3
"""Measures how long an order waits for a driver, and checks that no driver gets two orders.

Usage: docker compose up --build --wait && python3 scripts/load-test.py --drivers 1000 --orders 1000
Needs only the Python standard library.
"""

import argparse
import json
import random
import statistics
import sys
import time
import urllib.error
import urllib.request
import uuid
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime

ORDERS = "http://localhost:8081"
DRIVERS = "http://localhost:8082"
DISPATCH = "http://localhost:8083"


def call(method, url, body=None, headers=None):
    request = urllib.request.Request(
        url,
        method=method,
        data=None if body is None else json.dumps(body).encode(),
        headers={"Content-Type": "application/json", **(headers or {})},
    )
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


class City:
    """A square of at most 6.7 km at a random place, so that earlier runs do not interfere.

    Its diagonal is shorter than the search radius of 10 km, so every driver can reach every order.
    """

    def __init__(self):
        self.lat = random.uniform(-50, 50)
        self.lng = random.uniform(-170, 170)

    def point(self):
        return {"lat": self.lat + random.uniform(0, 0.06), "lng": self.lng + random.uniform(0, 0.06)}


def bring_driver_online(city):
    phone = str(random.randrange(10**11, 10**12))
    driver = call("POST", f"{DRIVERS}/api/drivers", {"name": "Load", "phone": phone, "vehicleType": "CAR"})
    call("POST", f"{DRIVERS}/api/drivers/{driver['id']}/online", {"location": city.point()})
    return driver["id"]


def place_order(city, api_latencies):
    body = {
        "customerId": "load-test",
        "packageDescription": "Box",
        "pickup": {"address": "A", "location": city.point()},
        "dropoff": {"address": "B", "location": city.point()},
    }
    started = time.perf_counter()
    order = call("POST", f"{ORDERS}/api/orders", body, {"Idempotency-Key": str(uuid.uuid4())})
    api_latencies.append((time.perf_counter() - started) * 1000)
    return order["id"]


def await_assignment(order_id, deadline):
    while time.monotonic() < deadline:
        try:
            dispatch = call("GET", f"{DISPATCH}/api/dispatches/{order_id}")
            if dispatch["status"] == "ASSIGNED":
                return dispatch
        except urllib.error.HTTPError as error:
            if error.code != 404:
                raise
        time.sleep(0.2)
    return None


def finish(dispatch):
    body = {"driverId": dispatch["driverId"]}
    call("POST", f"{DISPATCH}/api/dispatches/{dispatch['orderId']}/pickup", body)
    call("POST", f"{DISPATCH}/api/dispatches/{dispatch['orderId']}/complete", body)
    call("POST", f"{DRIVERS}/api/drivers/{dispatch['driverId']}/offline")


def summary(name, values):
    if len(values) < 2:
        print(f"{name:<34} no data")
        return
    cuts = statistics.quantiles(values, n=100)
    print(f"{name:<34} p50 {cuts[49]:7.1f} ms   p95 {cuts[94]:7.1f} ms   p99 {cuts[98]:7.1f} ms")


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--drivers", type=int, default=1000)
    parser.add_argument("--orders", type=int, default=1000)
    parser.add_argument("--rate", type=int, default=50, help="orders per second")
    args = parser.parse_args()

    city = City()
    with ThreadPoolExecutor(max_workers=64) as pool:
        print(f"Bringing {args.drivers} drivers online ...")
        list(pool.map(lambda _: bring_driver_online(city), range(args.drivers)))
        time.sleep(3)

        print(f"Placing {args.orders} orders at {args.rate} per second ...")
        api_latencies = []
        futures = []
        started = time.perf_counter()
        for i in range(args.orders):
            time.sleep(max(0.0, started + i / args.rate - time.perf_counter()))
            futures.append(pool.submit(place_order, city, api_latencies))
        order_ids = [future.result() for future in futures]
        elapsed = time.perf_counter() - started

        deadline = time.monotonic() + 60
        dispatches = [d for d in pool.map(lambda id: await_assignment(id, deadline), order_ids) if d]
        waits = [
            (datetime.fromisoformat(d["assignedAt"]) - datetime.fromisoformat(d["requestedAt"])).total_seconds() * 1000
            for d in dispatches
        ]
        shared = [driver for driver, count in Counter(d["driverId"] for d in dispatches).items() if count > 1]
        list(pool.map(finish, dispatches))

    print()
    print(f"Orders placed                      {len(order_ids)} in {elapsed:.1f} s ({len(order_ids) / elapsed:.0f} per second)")
    print(f"Orders assigned                    {len(dispatches)}")
    print(f"Drivers with more than one order   {len(shared)}")
    summary("POST /api/orders", api_latencies)
    summary("Order created -> driver assigned", waits)

    expected = min(args.orders, args.drivers)
    sys.exit(0 if len(dispatches) >= expected and not shared else 1)


if __name__ == "__main__":
    main()
