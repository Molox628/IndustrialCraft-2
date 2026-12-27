package ic2.port.energy;

/** Read-only remainder for the energy gauge. Grid transfers are still whole EU. */
public interface FractionalStorage {
    double storedFraction();
}
