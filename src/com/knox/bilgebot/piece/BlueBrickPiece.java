package com.knox.bilgebot.piece;

import java.awt.Color;

public class BlueBrickPiece extends StandardPiece {
    private static final Color ABOVE = new Color(24,115,203);
    private static final Color UNDER = new Color(13,91,178);
    public BlueBrickPiece() { super(ABOVE, UNDER); }
}
