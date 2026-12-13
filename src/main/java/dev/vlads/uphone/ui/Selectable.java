package dev.vlads.uphone.ui;

/**
 * A text box the mouse can select in. The one being typed in gets the mouse straight from {@link PhoneInputScreen},
 * in the window's own units: it remembers where it was drawn, so the apps do not pass anything on.
 */
interface Selectable {
    /** Puts the caret under the cursor; a double click takes everything. False when the box is not there. */
    boolean press(double gx, double gy, boolean twice);

    /** The button is still down: everything from the press to here is selected. */
    void dragTo(double gx, double gy);

    /** The box with the keyboard, or null. */
    Selectable[] ACTIVE = new Selectable[1];
}
