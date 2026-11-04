package io.github.dmlpyunus.approvalsystem.integration;

/**
 * What the requests of a connected system are called, for the people who read them.
 *
 * @param type the code the system's requests are filed under, such as {@code price-change}
 * @param name what a request of this type is called, such as "Fiyat değişikliği"
 * @param system what the system is called, such as "Online mağaza"
 */
public record RequestTypeView(String type, String name, String system) {
}
