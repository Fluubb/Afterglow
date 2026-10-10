package dev.afterglow.mod;

/** Implemented on BufferBuilder by BufferBuilderMixin. */
public interface BlockBitsHolder {
    void afterglow$setHolder(int[] holder);

    int[] afterglow$holder();
}
