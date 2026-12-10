package com.hexvane.aetherhaven.diamondui;

final class RNode implements Comparable<RNode> {
   final int x;
   final int y;
   final int z;
   final double elev;
   boolean door;
   double g;
   double f;
   double rough;
   RNode parent;
   boolean closed;

   RNode(int var1, int var2, int var3, double var4) {
      this.x = var1;
      this.y = var2;
      this.z = var3;
      this.elev = var4;
   }

   public int compareTo(RNode var1) {
      int var2 = Double.compare(this.f, var1.f);
      return var2 != 0 ? var2 : Double.compare(var1.g, this.g);
   }
}
