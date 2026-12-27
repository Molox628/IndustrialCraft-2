package ic2.port.automation;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static ic2.port.automation.Automation.*;
import static ic2.port.automation.AutomationLayout.*;

class AutomationLayoutTest {
    @Test void allOriginalSlotsAndOldStockHaveOneOwner() {
        for (var kind : Automation.values()) {
            var main = of(kind,false);
            int expected = switch (kind) {
                case BATCH_CRAFTER -> 69;
                case SORTING_MACHINE -> 93;
                case FLUID_REGULATOR -> 39;
                case WEIGHTED_ITEM_DISTRIBUTOR -> 45;
                default -> 38;
            };
            assertEquals(expected,main.cells().size(),kind.name());
            var physical = new HashSet<Integer>();
            var player = new HashSet<Integer>();
            var virtual = new HashSet<Integer>();
            var coordinates = new HashSet<Integer>();
            for (var c : main.cells()) {
                assertTrue(c.x() > 0 && c.x()+16 < main.width() && c.y() > 0 && c.y()+16 < main.height());
                assertTrue(coordinates.add(c.x()+main.width()*c.y()));
                if (c.physical()) assertTrue(physical.add(c.slot()));
                else if (c.role()==Role.PLAYER) assertTrue(player.add(c.slot()));
                else assertTrue(virtual.add(c.slot()));
            }
            assertEquals(36,player.size());
            assertEquals(kind.sampleCount(),virtual.size());
            if (retired(kind).length > 0) for (var cell : of(kind,true).cells()) if (cell.physical()) {
                assertEquals(Role.RECOVERY,cell.role());
                assertTrue(cell.output());
                assertTrue(physical.add(cell.slot()));
            }
            int oldSize = kind==SORTING_MACHINE ? 54 : kind==BATCH_CRAFTER ? 36 : 9;
            for (int i=0;i<oldSize;i++) assertTrue(physical.contains(i),kind+" lost old slot "+i);
        }
    }

    private static void checkArea(ControlArea area,int action,int x,int y,int right,int bottom,boolean direct) {
        assertEquals(action,area.action());
        assertTrue(area.contains(x,y));
        assertTrue(area.contains(right,bottom));
        assertTrue(area.contains(right+0.9,bottom+0.9));
        assertFalse(area.contains(x-0.1,y));
        assertFalse(area.contains(x,y-0.1));
        assertFalse(area.contains(right+1,y));
        assertFalse(area.contains(x,bottom+1));
        assertTrue(area.accepts(true));
        assertEquals(direct,area.accepts(false));
    }

    @Test void weightedAndSortingIncludeLastPixelWithoutGrowingTheSprite() {
        for (var kind : new Automation[]{WEIGHTED_ITEM_DISTRIBUTOR,WEIGHTED_FLUID_DISTRIBUTOR}) {
            var buttons = of(kind,false).controls();
            assertEquals(30,buttons.size());
            for (int i = 0; i < 30; i++) {
                int x = 63+i%6*18, y = 17+i/6*18;
                checkArea(buttons.get(i),i,x,y,x+16,y+16,false);
                assertEquals(16,buttons.get(i).width());
                assertEquals(16,buttons.get(i).height());
            }
        }
        var sorting = of(SORTING_MACHINE,false).controls();
        assertEquals(6,sorting.size());
        for (int i = 0; i < 6; i++) {
            checkArea(sorting.get(i),i,42,18+20*i,60,36+20*i,false);
            assertEquals(18,sorting.get(i).width());
            assertEquals(18,sorting.get(i).height());
        }
    }

    @Test void directFluidActionsAcceptAnyButtonOnlyInsideThePrintedTargets() {
        var mode = of(FLUID_DISTRIBUTOR,false).controls();
        assertEquals(1,mode.size());
        checkArea(mode.getFirst(),0,117,58,135,66,true);
        var regulator = of(FLUID_REGULATOR,false).controls();
        assertEquals(10,regulator.size());
        int[] delta = {1000,100,10,1,-1000,-100,-10,-1};
        for (int i = 0; i < 8; i++) {
            int x = 102+10*(i%4), y = i<4?44:68;
            checkArea(regulator.get(i),i,x,y,x+8,y+8,true);
            assertEquals(delta[i],rateDelta(regulator.get(i).action()));
        }
        checkArea(regulator.get(8),8,151,44,161,52,true);
        checkArea(regulator.get(9),9,151,68,161,76,true);
        assertTrue(of(BATCH_CRAFTER,false).controls().isEmpty());
        for (var kind : Automation.values()) if (retired(kind).length > 0) assertTrue(of(kind,true).controls().isEmpty());
    }

    @Test void samplesCopyOneOrAnEntireBatchAndNeverExceedTheItemLimit() {
        assertEquals(7,sampleCount(0,7,false,64,false));
        assertEquals(8,sampleCount(7,7,true,64,true));
        assertEquals(64,sampleCount(42,41,true,64,false));
        assertEquals(60,sampleCount(64,60,false,64,true));
        assertEquals(1,sampleCount(0,60,false,64,true));
        assertEquals(16,sampleCount(7,40,false,16,true));
        assertEquals(1,sampleCount(0,64,false,1,false));
        assertEquals(0,sampleCount(6,0,false,64,false));
        assertEquals(3,sampleCount(7,0,false,64,true));
    }

    @Test void matrixClosesGapsReplacesRowsAndRejectsTheIntake() {
        var order = new Priority();
        assertArrayEquals(new int[]{1,2,3,4,5,0},java.util.stream.IntStream.range(0,6)
                .map(AutomationLayout::side).toArray());
        assertFalse(order.click(0,2,2));
        assertFalse(order.click(5,1,2));
        assertTrue(order.click(0,5,2));
        assertTrue(order.click(4,4,2));
        assertTrue(order.click(3,0,2));
        assertArrayEquals(new int[]{5,4,0},order.order());
        order.click(0,3,2);
        assertArrayEquals(new int[]{3,4,0},order.order());
        order.click(1,4,2);
        assertArrayEquals(new int[]{3,0},order.order());
        order.click(0,0,2);
        assertArrayEquals(new int[]{0},order.order());
    }

    @Test void passiveFillIsRestrictedToTheOriginalSides() {
        for (int input = 0; input < 6; input++) for (int face = 0; face < 6; face++) {
            assertEquals(input==face,FLUID_DISTRIBUTOR.acceptsFluid(input,face,false));
            assertEquals(input!=face,FLUID_DISTRIBUTOR.acceptsFluid(input,face,true));
            assertEquals(input==face,WEIGHTED_FLUID_DISTRIBUTOR.acceptsFluid(input,face,true));
            assertEquals(input!=face,FLUID_REGULATOR.acceptsFluid(input,face,false));
            assertFalse(SORTING_MACHINE.acceptsFluid(input,face,true));
        }
    }

    @Test void overclockingAndCapacityUseTheOriginalRoundingWithoutOverflow() {
        assertEquals(new Rates(1,20080,40,2,1),BATCH_CRAFTER.rates(0,0,0));
        var upgraded = BATCH_CRAFTER.rates(2,2,1);
        assertEquals(new Rates(3,30100,20,5,1),upgraded);
        assertEquals(10,upgraded.rescale(20,40));
        var extreme = BATCH_CRAFTER.rates(256,0,0);
        assertEquals(Integer.MAX_VALUE,extreme.capacity());
        assertEquals(Integer.MAX_VALUE,extreme.cost());
        assertEquals(1,extreme.duration());
        assertEquals(64,extreme.operations());
        assertEquals(5,SORTING_MACHINE.rates(0,3,0).tier());
    }
}
