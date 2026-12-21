Status: DONE
Model: done by Claude in chat
Chat: none

## Log
- Owner's test on OPPO A38: P8 raised Wi-Fi from about 4 ms to about 30 ms and made Bluetooth unplayable. Which P8 change did it is NOT known.
- All P8 transport changes are now off by default and behave like P7: unbuffered source, BLE fast dispatch + 100 ms repeat, 2M PHY, 20 ms keep-alive, Wi-Fi socket binding. Stored under new keys (`exp*`) because P8 saved them as true.
- Haptics and the 0.08 dead zone are back to P7. On the PC, WLAN and power tuning run only with `--tune`.
- Kept from P8: game dead-zone compensation, the latency test, STATS.
- Rule from now on: one timing change at a time, off by default, turned on only after a phone test shows lower numbers.
