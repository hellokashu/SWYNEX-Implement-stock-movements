# SWYNEX-Implement-stock-movements
Java implementation of a warehouse stock movement service (SWYNEX Task 2) that applies inbound and outbound movements without negative balances, with validation evidence and audit logging.
# SWYNEX-Implement-stock-movements

## Overview
Java implementation of a simulated **Warehouse Stock Movement Service** (Task 02). It processes inbound (`in`) and outbound (`out`) stock movements per `(sku, warehouse)` pair while strictly preventing negative inventory balances.

## Input Fields
Uses `data/mock-input.json` (24 records, 5 fields):
- `movement_id` (String): Unique identifier for the movement
- `sku` (String): Product SKU code
- `direction` (String): `in` or `out`
- `quantity` (Integer): Positive unit count
- `warehouse` (String): Warehouse identifier (`WH-A`, `WH-B`)

## Assumptions & Decisions
1. **Baseline reconstruction:** Because no prior task output file was supplied, each `(sku, warehouse)` pair starts at a baseline balance of `0`.
2. **Per-warehouse isolation:** Stock is tracked independently per `(sku, warehouse)` key (e.g., `SKU-001` in `WH-B` is separate from `SKU-001` in `WH-A`).
3. **No negative balances:** Any outbound movement that would drop the balance below `0` is `REJECTED` and logged; the existing balance remains unchanged.
4. **No silent defaults:** Missing or invalid fields (`null`, blank strings, non-positive quantities, invalid direction) are explicitly rejected with a clear audit reason.

## Setup & How to Run
Requires **Java 17+**. No external libraries needed.

```bash
# 1. Save the provided mock-input.json into data/mock-input.json
mkdir -p data src output

# 2. Compile
javac -d out src/StockMovementApp.java

# 3. Run
java -cp out StockMovementApp data/mock-input.json
