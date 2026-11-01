/**
 * Sends approved orders to the exchange and reports what it answered.
 * <p>
 * Approved orders arrive on the {@code order-events} Kafka topic, the way any system outside the application
 * would read them. Each is sent to the exchange over TCP. An order the exchange does not answer for is tried
 * again later through retry topics, without holding up the orders behind it; after the last attempt it lands on
 * a dead-letter topic, where the exchange is asked what became of it, since the answers may have been lost after
 * it executed the order. An order the exchange refuses is reported at once. The exchange answers an order it has
 * seen before with the same answer, so an order sent twice is executed once.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Execution")
package io.github.dmlpyunus.approvalsystem.execution;
