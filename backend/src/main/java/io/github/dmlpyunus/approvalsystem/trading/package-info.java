/**
 * The demo domain: stock orders that must be approved before they are sent to the exchange.
 * <p>
 * This module is one client of the approval engine. It turns an order's amount into a severity level,
 * asks the engine for approval and follows the outcome through the engine's events.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Trading (demo)")
package io.github.dmlpyunus.approvalsystem.trading;
