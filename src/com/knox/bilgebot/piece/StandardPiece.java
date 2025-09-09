package com.knox.bilgebot.piece;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Standard match-making tiles (normals). */
public abstract class StandardPiece extends Piece {

    public static final List<StandardPiece> pieces =
            Collections.unmodifiableList(populatePieces());

    protected StandardPiece(Color centerColor, Color centerColorWater) {
        super(centerColor, centerColorWater);
    }

    private static List<StandardPiece> populatePieces() {
        ArrayList<StandardPiece> list = new ArrayList<>();
        list.add(new BlueBrickPiece());
        list.add(new CyanMarblePiece());
        list.add(new ShellPiece());
        list.add(new TealMarblePiece());
        list.add(new WaveBrickPiece());
        // (add CyanBrickPiece / PentagonPiece later when you’ve sampled them)
        return list;
    }
}
