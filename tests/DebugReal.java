import io.github.yg.cursorpack.model.CursorRoles;
public class DebugReal {
    public static void main(String[] a) {
        String[] names = {"normal_select.cur","link_select.cur","text_select.cur","busy.cur","working_in_background.cur",
            "precision_select.cur","help_select.cur","unavailable.cur","move.cur","horizontal_resize.cur",
            "vertical_resize.cur","diagonal_resize_nesw.cur","diagonal_resize_nwse.cur","handwriting.cur",
            "location_select.cur","person_select.cur","alternate_select.cur"};
        for (String n : names) System.out.println(n + " -> " + CursorRoles.guessFromFileName(n));
    }
}
