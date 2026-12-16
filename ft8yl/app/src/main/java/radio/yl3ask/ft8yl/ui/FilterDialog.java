package radio.yl3ask.ft8yl.ui;
/**
 * Filter dialog for log queries.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.RadioButton;

import radio.yl3ask.ft8yl.R;

public class FilterDialog extends Dialog {
    private static final String TAG = "FilterDialog";

    private LogViewModel logModel;
    private RadioButton filterAllButton,filterIsQslButton,filterNoneQslButton;

    public FilterDialog(Context  context,LogViewModel logModel) {
        super(context, R.style.HelpDialog);
        this.logModel = logModel;

    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.filter_dialog_layout);
        filterAllButton= (RadioButton) findViewById(R.id.filterAllRadioButton);
        filterIsQslButton= (RadioButton) findViewById(R.id.filterIsQSLRadioButton);
        filterNoneQslButton= (RadioButton) findViewById(R.id.filterNoneQSLRadioButton);

        View.OnClickListener onClickListener=new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                //Log.e(TAG, "onClick: ---------------->" );
                if (filterAllButton.isChecked()){
                    logModel.setFilter(0);
                }
                if (filterIsQslButton.isChecked()){
                    logModel.setFilter(1);
                }
                if (filterNoneQslButton.isChecked()){
                    logModel.setFilter(2);
                }
                FilterDialog.this.dismiss();
            }
        };
        filterAllButton.setOnClickListener(onClickListener);
        filterIsQslButton.setOnClickListener(onClickListener);
        filterNoneQslButton.setOnClickListener(onClickListener);
    }


    @Override
    public void show() {
        super.show();
        WindowManager.LayoutParams params = getWindow().getAttributes();
        //Dialog size: 60% of the screen
        int height=getWindow().getWindowManager().getDefaultDisplay().getHeight();
        int width=getWindow().getWindowManager().getDefaultDisplay().getWidth();
        params.height = (int) (height * 0.6);
        if (width>height) {
            params.width = (int) (width * 0.6);
            params.height = (int) (height * 0.6);
        }else {
            params.width= (int) (width * 0.8);
            params.height = (int) (height * 0.5);
        }
        getWindow().setAttributes(params);
        switch (logModel.getCurrent().filter){
            case 1:
                filterIsQslButton.setChecked(true);//QSL only
                break;
            case 2:
                filterNoneQslButton.setChecked(true);//non-QSL only
                break;
            default:
                filterAllButton.setChecked(true);//show all
        }
    }




}
