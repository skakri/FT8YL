package radio.yl3ask.ft8yl.count;
/**
 * QSO log statistics screen
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.database.DatabaseWork;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import radio.yl3ask.ft8yl.RadioSession;
import radio.yl3ask.ft8yl.databinding.FragmentCountBinding;

public class CountFragment extends Fragment {
    private DatabaseWork.Request counts;

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        FragmentCountBinding binding = FragmentCountBinding.inflate(inflater, container, false);
        binding.countRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        counts = CountDbOpr.load(RadioSession.host(this).databaseOpr.getDb(),
                charts -> binding.countRecyclerView.setAdapter(new CountInfoAdapter(requireContext(), charts)),
                DatabaseWork::report);
        return binding.getRoot();
    }

    @Override
    public void onDestroyView() {
        counts.cancel();
        counts = null;
        super.onDestroyView();
    }
}
